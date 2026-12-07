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
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalFocusManager
import androidx.tv.material3.Border
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import com.grant.freestreaminghub.HubApp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.grant.freestreaminghub.data.Game
import com.grant.freestreaminghub.data.GameState
import com.grant.freestreaminghub.data.LiveFeedResult
import com.grant.freestreaminghub.data.Sports
import com.grant.freestreaminghub.data.gameForStream
import kotlinx.coroutines.flow.first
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.grant.freestreaminghub.data.LiveEvent
import com.grant.freestreaminghub.data.LiveSportsFeedRepository
import com.grant.freestreaminghub.data.MediaDataSources
import com.grant.freestreaminghub.data.StreamPlayer
import com.grant.freestreaminghub.ui.components.Keys
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.input.pointer.pointerInput
import com.grant.freestreaminghub.ui.components.Spinner
import com.grant.freestreaminghub.ui.components.PrimaryButton
import com.grant.freestreaminghub.ui.components.SoundFx
import com.grant.freestreaminghub.ui.theme.Hub
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.runtime.rememberCoroutineScope

/**
 * Multi-View: 1 to 4 live streams on screen at once (side by side, one big + two small, or a
 * 2×2 grid). Move between boxes with the D-pad; the box you're on is the one you hear (the
 * others play muted). OK makes the box full screen; OK or Back goes back to the grid. Up from
 * the top boxes opens the games panel to add, remove or swap streams without stopping the others.
 *
 * [eventIds] are the feed's event ids, comma-separated, in box order.
 */
@Composable
fun MultiViewPlayerScreen(eventIds: String, onExit: () -> Unit) {
    val ids = remember(eventIds) { eventIds.split(',').filter { it.isNotBlank() }.take(MediaDataSources.MAX_MULTI_VIEW) }
    // Look the events up from the feed's last fetch, or fetch again if the app was restarted.
    val events by produceState<List<LiveEvent>?>(null, ids) {
        if (ids.any { LiveSportsFeedRepository.find(it) == null }) LiveSportsFeedRepository.events()
        value = ids.mapNotNull { LiveSportsFeedRepository.find(it) }.filter { it.isBroadcast && !it.webPage }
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

/** One box's stream: its current link (replaced if the link dies mid-game), its player and status. */
private class StreamBox(event: LiveEvent, player: StreamPlayer) {
    var event by mutableStateOf(event)
    var player by mutableStateOf(player)
    /** Looking up a newer link after a failure. */
    var recovering by mutableStateOf(false)
    val buffering get() = recovering || player.buffering
    var failed by mutableStateOf(false)
    var failures = 0
    /** The game this stream shows, kept up to date (null when it matches none). */
    var game by mutableStateOf<Game?>(null)
        private set
    /**
     * The game as the stream shows it now: the score from [StreamPlayer.behindLiveMs] ago, so the
     * score bug never changes before the play is on screen. Until there's a snapshot that old
     * (the first ~minute), the oldest one there is.
     */
    var shownGame by mutableStateOf<Game?>(null)
        private set
    private val history = ArrayDeque<Pair<Long, Game>>()

    fun update(g: Game?) {
        game = g
        if (g == null) { history.clear(); shownGame = null; return }
        if (history.isNotEmpty() && history.last().second.id != g.id) history.clear()
        history.addLast(System.currentTimeMillis() to g)
        // Five minutes is plenty for any stream's delay.
        while (history.size > 2 && System.currentTimeMillis() - history[1].first > 300_000) history.removeFirst()
        catchUp()
    }

    /** Moves [shownGame] to the newest snapshot the stream has reached. */
    fun catchUp() {
        val due = System.currentTimeMillis() - player.behindLiveMs()
        shownGame = history.lastOrNull { it.first <= due }?.second ?: history.firstOrNull()?.second
    }
    val gameOver get() = game?.state == GameState.Final
    /** On a commercial break (the player's own detector, see BreakDetector). */
    val onBreak get() = player.onBreak
    /** Something you'd want to hear: playing, and not on a break. */
    val watchable get() = !failed && !buffering && player.playing && !player.onBreak
    val name get() = game?.let { "${it.away.shortName} vs ${it.home.shortName}" } ?: event.title
}

/** A live stream the games panel offers, with its game when it matches one. */
private data class Choice(val event: LiveEvent, val game: Game?, val mine: Boolean)

@Composable
private fun MultiView(events: List<LiveEvent>, onExit: () -> Unit) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    // The boxes in screen order. Streams can be added, removed, swapped (games panel) and moved (hold OK).
    val boxes = remember { mutableStateListOf<StreamBox>() }
    val focus = remember { List(MediaDataSources.MAX_MULTI_VIEW) { FocusRequester() } }
    // The box you're on (and hear). Starts on the first one.
    var active by remember { mutableIntStateOf(0) }
    // Move mode (hold OK): the box holding the stream you picked up, or -1. It travels with
    // focus; [orderBefore] is the layout to go back to if you press Back.
    var moving by remember { mutableIntStateOf(-1) }
    var orderBefore by remember { mutableStateOf<List<StreamBox>>(emptyList()) }
    // The box shown full screen, or -1 for the grid.
    var expanded by remember { mutableIntStateOf(-1) }
    var hintVisible by remember { mutableStateOf(true) }
    // The games panel (Up from the top boxes): add, remove or swap streams without leaving.
    var editing by remember { mutableStateOf(false) }
    // A short message at the bottom ("Game over: ... was removed"), cleared after a few seconds.
    var notice by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(notice) {
        if (notice != null) {
            delay(5_000)
            notice = null
        }
    }
    // Last mouse move (desktop app): shows the Games button for a few seconds.
    var pointerAt by remember { mutableLongStateOf(0L) }
    var pointerRecent by remember { mutableStateOf(false) }
    LaunchedEffect(pointerAt) {
        pointerRecent = pointerAt > 0
        delay(3_000)
        pointerRecent = false
    }
    fun openGames() {
        editing = true
        hintVisible = false
        SoundFx.select()
    }

    // The box you're on gets full resolution (and best quality when it fills the screen); the box
    // you hear ([sound], see the commercial-break part below) gets the sound.
    lateinit var applyFocus: () -> Unit

    // Recovery for one box: look up the newest link for its game and swap in a new player
    // (the other boxes keep playing); with no newer link, retry the same one. After 3 failures
    // in a row the box shows "This stream stopped".
    lateinit var recover: (StreamBox) -> Unit
    lateinit var finish: (StreamBox) -> Unit
    fun listen(box: StreamBox, player: StreamPlayer) {
        player.onError = error@{
            if (box.player !== player || box !in boxes) return@error
            // The game is over and so is its stream: nothing to retry.
            if (box.gameOver) return@error finish(box)
            box.failures++
            if (box.failures >= 3) box.failed = true else recover(box)
        }
    }
    fun newBox(e: LiveEvent): StreamBox {
        val player = MediaDataSources.buildMultiViewPlayer(e)
        return StreamBox(e, player).also { listen(it, player) }
    }
    recover = { box ->
        val old = box.event
        box.recovering = true
        scope.launch {
            val fresh = runCatching { LiveSportsFeedRepository.freshFor(old) }.getOrNull()
            if (box !in boxes) return@launch
            if (fresh != null && fresh.streamUrl != old.streamUrl) {
                val next = MediaDataSources.buildMultiViewPlayer(fresh)
                val dead = box.player
                box.event = fresh
                listen(box, next)
                box.player = next
                dead.release()
                applyFocus()
            } else {
                delay(3_000)
                if (box !in boxes) return@launch
                box.player.retry()
            }
            box.recovering = false
        }
    }
    // A box that's playing again has recovered: its failure count starts over.
    LaunchedEffect(Unit) {
        snapshotFlow { boxes.map { it.player.playing } }.collect { boxes.forEach { b -> if (b.player.playing) b.failures = 0 } }
    }
    remember { events.take(MediaDataSources.MAX_MULTI_VIEW).forEach { boxes.add(newBox(it)) }; true }
    // Each box's game (score bug, and whether it's over): every 15 s while one is live. The games
    // panel opens with the latest of these instead of fetching every league again first.
    var latestGames by remember { mutableStateOf<List<Game>?>(null) }
    LaunchedEffect(Unit) {
        while (true) {
            val games = runCatching { Sports.games() }.getOrNull()
            if (games != null) {
                latestGames = games
                val shown = boxes.toList()
                val matched = withContext(Dispatchers.Default) { shown.map { gameForStream(it.event, games) } }
                shown.forEachIndexed { i, b -> b.update(matched[i]) }
            }
            delay(if (boxes.any { it.game?.state == GameState.Live }) 10_000 else 60_000)
        }
    }
    // The score bugs follow each stream's delay (see StreamBox.shownGame).
    LaunchedEffect(Unit) {
        while (true) {
            delay(1_000)
            boxes.forEach { it.catchUp() }
        }
    }

    // Commercial breaks. Every player checks its own sound (and picture while drawn) each second
    // (BreakDetector); boxes show "On break". With "sound follows the game" on, when the box you
    // chose goes to a break you hear another box that's on (your teams first), and your box again
    // as soon as its game is back. That includes moving onto a box that's already on a break (Grant,
    // 2026-11-12: you never want to hear the ad). With "mute commercials" on, when every box is on a
    // break it goes quiet. Full screen works like the single player: quiet during breaks.
    val prefs by HubApp.settings.prefs.collectAsStateWithLifecycle(null)
    val follow = prefs?.soundFollowsGame ?: false
    val muteFull = prefs?.muteCommercials ?: false
    val favs by HubApp.settings.favoriteTeams.collectAsStateWithLifecycle(emptySet())
    val detect = follow || muteFull
    LaunchedEffect(detect, boxes.map { it.player }) { boxes.forEach { it.player.detectBreaks = detect } }
    // The box you hear (normally [active]).
    var sound by remember { mutableIntStateOf(0) }
    // The box you're on and the one you hear are checked every 2 s, the others every 5 s, and every
    // box every 2 s while yours is on a break (so sound moves to one that's really on).
    val homeOnBreak = boxes.getOrNull(active)?.onBreak == true
    LaunchedEffect(boxes.map { it.player }, active, sound, homeOnBreak) {
        boxes.forEachIndexed { i, b -> b.player.breakEverySec = if (i == active || i == sound || homeOnBreak) 2 else 5 }
    }
    LaunchedEffect(follow, favs) {
        var lastHome = -1
        snapshotFlow { Triple(active, expanded, boxes.map { Triple(it.onBreak, it.watchable, it.game) }) }.collect { (home, full, _) ->
            val homeBox = boxes.getOrNull(home) ?: return@collect
            val sameHome = home == lastHome
            lastHome = home
            val target = when {
                full >= 0 || !follow || !homeBox.onBreak -> home
                else -> {
                    val others = boxes.indices.filter { it != home && boxes[it].watchable }
                    when {
                        others.isEmpty() -> home // everything's on a break: stay
                        sound in others -> sound // already on a good one: no hopping around
                        else -> others.firstOrNull { boxes[it].game?.involves(favs) == true } ?: others.first()
                    }
                }
            }
            if (target != sound) {
                com.grant.freestreaminghub.data.MediaDataSources.debugLog(
                    "HubBreaks",
                    "sound $sound -> $target home=$home full=$full follow=$follow states=" +
                        boxes.joinToString(",") { b -> "${if (b.onBreak) "B" else "g"}${if (b.watchable) "w" else "-"}${if (b.buffering) "buf" else ""}" },
                )
                val from = boxes.getOrNull(sound)
                if (target != home) notice = "Commercial on ${homeBox.name}: you're hearing ${boxes[target].name}"
                else if (sameHome && from != null && sound != home && !homeBox.onBreak) notice = "${homeBox.name} is back"
                sound = target
            }
        }
    }
    // Quiet during a break, like the single player: full screen, or the grid when the box you'd hear
    // is on one (every box on a break, or "sound follows" off).
    val quiet = muteFull && boxes.getOrNull(if (expanded >= 0) expanded else sound)?.onBreak == true

    // Games panel actions. Removing or adding changes the layout, so full screen goes back to the grid.
    fun remove(i: Int) {
        if (boxes.size <= 1) return
        val box = boxes.removeAt(i)
        box.player.release()
        expanded = -1
        if (active > i || active >= boxes.size) active = (active - 1).coerceAtLeast(0)
    }
    // A finished game whose stream stopped leaves the screen by itself (the last box stays, saying so).
    finish = { box ->
        val i = boxes.indexOf(box)
        if (i >= 0) {
            if (boxes.size > 1) {
                remove(i)
                notice = "Game over: ${box.game?.let { "${it.away.shortName} vs ${it.home.shortName}" } ?: box.event.title} was removed"
            } else {
                box.failed = true
            }
        }
    }
    // A box that had already stopped when its game went final.
    LaunchedEffect(Unit) {
        snapshotFlow { boxes.filter { it.failed && it.gameOver } }
            .collect { done -> done.forEach { if (boxes.size > 1) finish(it) } }
    }
    fun pick(c: Choice) {
        val onScreen = boxes.indexOfFirst { it.event.id == c.event.id || it.event.streamUrl == c.event.streamUrl }
        when {
            onScreen >= 0 -> remove(onScreen)
            boxes.size < MediaDataSources.MAX_MULTI_VIEW -> { boxes.add(newBox(c.event)); expanded = -1 }
            else -> {
                // Full: the new stream takes the place of the box you were on.
                val old = boxes[active]
                boxes[active] = newBox(c.event)
                old.player.release()
            }
        }
    }

    DisposableEffect(Unit) {
        // Leaving the app (minimized on the PC, not just another window clicked) pauses everything; coming
        // back rejoins each stream at the live edge.
        val observer = LifecycleEventObserver { _, ev ->
            when (ev) {
                Lifecycle.Event.ON_STOP -> boxes.forEach { it.player.pause() }
                Lifecycle.Event.ON_START -> boxes.forEach { it.player.goLive() }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            boxes.forEach { it.player.release() }
        }
    }

    // Sound and quality follow focus (and breaks), and are set again whenever a box's player changes.
    applyFocus = {
        MediaDataSources.setMultiViewFocus(
            boxes.map { it.player }, active, fullScreen = expanded >= 0,
            sound = if (quiet) -1 else sound.coerceIn(0, (boxes.size - 1).coerceAtLeast(0)),
        )
    }
    val players = boxes.map { it.player }
    LaunchedEffect(active, expanded, players, sound, quiet) { applyFocus() }
    // Put focus back on the right box whenever the layout changes (start, full screen, panel closed).
    LaunchedEffect(expanded, editing, boxes.size) { if (!editing) runCatching { focus[active].requestFocus() } }
    LaunchedEffect(Unit) {
        delay(6_000)
        hintVisible = false
    }

    // Back: close the games panel, cancel a move (layout goes back), leave full screen, leave Multi-View.
    BackHandler(enabled = editing) { editing = false; SoundFx.back() }
    BackHandler(enabled = !editing && moving >= 0) {
        orderBefore.forEachIndexed { s, b -> boxes[s] = b }
        moving = -1
        SoundFx.back()
    }
    BackHandler(enabled = !editing && moving < 0 && expanded >= 0) { expanded = -1 }
    BackHandler(enabled = !editing && moving < 0 && expanded < 0) { onExit() }

    // i = the box (slot).
    val tile = @Composable { i: Int, modifier: Modifier ->
        val box = boxes[i]
        Tile(
            event = box.event,
            player = box.player,
            focused = active == i,
            showFocus = expanded < 0 && boxes.size > 1 && !editing,
            moving = moving == i,
            buffering = box.buffering,
            failed = box.failed,
            onBreak = box.onBreak && detect,
            heard = sound == i && !quiet && boxes.size > 1,
            quiet = quiet && expanded == i,
            game = box.shownGame,
            canRemove = boxes.size > 1,
            enabled = !editing,
            modifier = modifier.focusRequester(focus[i]),
            onFocused = {
                if (active != i) {
                    // Carrying a stream: it swaps into the box you move to.
                    if (moving >= 0 && moving != i) {
                        val carried = boxes[moving]
                        boxes[moving] = boxes[i]
                        boxes[i] = carried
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
                    box.failed -> { box.failed = false; box.failures = 0; recover(box) } // "Try again"
                    expanded >= 0 -> expanded = -1
                    else -> expanded = i
                }
            },
            onLongPress = {
                // On a stopped stream: remove it. Otherwise pick up this box's stream (grid only).
                if (box.failed && moving < 0) {
                    if (boxes.size > 1) { remove(i); SoundFx.back() }
                } else if (expanded < 0 && boxes.size > 1 && moving < 0) {
                    orderBefore = boxes.toList()
                    moving = i
                    SoundFx.select()
                }
            },
        )
    }

    Box(
        Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { e ->
                // Up with nothing above (top row, or full screen), or the remote's menu key, opens the games panel.
                if (editing || moving >= 0 || e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val up = e.key == Key.DirectionUp
                if (!up && e.key != Key.Menu && e.key != Key.G) return@onPreviewKeyEvent false
                if (up && focusManager.moveFocus(FocusDirection.Up)) return@onPreviewKeyEvent true
                openGames()
                true
            }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent()
                        pointerAt = System.currentTimeMillis()
                    }
                }
            },
    ) {
        if (expanded >= 0 && expanded < boxes.size) {
            // Only the full-screen box is drawn; the others keep playing (muted) and reappear on Back.
            tile(expanded, Modifier.fillMaxSize())
        } else {
            MultiViewGrid(boxes.size, tile)
        }

        AnimatedVisibility(
            visible = moving >= 0,
            enter = fadeIn(tween(150)),
            exit = fadeOut(tween(250)),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            Text(
                "Moving  ·  ${Keys.ARROWS} to choose a spot  ·  ${Keys.OK} to drop it  ·  ${Keys.BACK} to cancel",
                style = MaterialTheme.typography.labelMedium,
                color = Hub.Ink,
                modifier = Modifier
                    .padding(bottom = 20.dp)
                    .background(Hub.Gold, RoundedCornerShape(50))
                    .padding(horizontal = 20.dp, vertical = 8.dp),
            )
        }
        AnimatedVisibility(
            visible = hintVisible && moving < 0 && !editing,
            enter = fadeIn(tween(220)),
            exit = fadeOut(tween(400)),
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            Text(
                "Multi-View  ·  move to a box to hear it  ·  ${Keys.OK} for full screen  ·  ${Keys.HOLD_OK} to move  ·  ${Keys.GAMES}  ·  ${Keys.BACK} to leave",
                style = MaterialTheme.typography.labelMedium,
                color = Color.White,
                modifier = Modifier
                    .padding(top = 20.dp)
                    .background(Color.Black.copy(alpha = 0.7f), RoundedCornerShape(50))
                    .padding(horizontal = 20.dp, vertical = 8.dp),
            )
        }
        AnimatedVisibility(
            visible = pointerRecent && !editing && moving < 0,
            enter = fadeIn(tween(150)),
            exit = fadeOut(tween(300)),
            modifier = Modifier.align(Alignment.TopEnd),
        ) {
            Text(
                "Games",
                style = MaterialTheme.typography.labelLarge,
                color = Color.White,
                modifier = Modifier
                    .padding(top = 20.dp, end = 20.dp)
                    .background(Color.Black.copy(alpha = 0.75f), RoundedCornerShape(50))
                    .clickable { openGames() }
                    .padding(horizontal = 20.dp, vertical = 8.dp),
            )
        }
        // No fade: on the TV, 4 videos are blended into the 4K picture by the graphics chip, and each
        // fade frame redrew this big panel on top; it opened noticeably slower (2026-12-02).
        if (editing) {
            Box(Modifier.align(Alignment.CenterEnd)) {
                GamesPanel(boxes, active, latestGames, onPick = { pick(it); SoundFx.select() })
            }
        }
        AnimatedVisibility(
            visible = notice != null && !editing && moving < 0,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(400)),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            Text(
                notice.orEmpty(),
                style = MaterialTheme.typography.labelMedium,
                color = Color.White,
                modifier = Modifier
                    .padding(bottom = 20.dp)
                    .background(Color.Black.copy(alpha = 0.8f), RoundedCornerShape(50))
                    .padding(horizontal = 20.dp, vertical = 8.dp),
            )
        }
    }
}

/**
 * The games panel on the right: the streams on screen first (in box order, so they're quick to
 * remove), then every other live stream in the list, your teams' games first. OK on one that's
 * on screen removes it; on another one adds it (or, with 4 on screen, swaps it into the box you
 * were on). The streams keep playing behind it; Back closes it.
 */
@Composable
private fun GamesPanel(boxes: List<StreamBox>, active: Int, knownGames: List<Game>?, onPick: (Choice) -> Unit) {
    val choices by produceState<List<Choice>?>(null) {
        val favs = HubApp.settings.favoriteTeams.first()
        val shown = boxes.map { it.event }
        // Matching streams to games is real work on a full Saturday; off the main thread, so the
        // boxes and the remote stay responsive meanwhile.
        suspend fun build(feed: List<LiveEvent>, games: List<Game>): List<Choice> = withContext(Dispatchers.Default) {
            fun choice(e: LiveEvent) = gameForStream(e, games).let { g -> Choice(e, g, g?.involves(favs) == true) }
            // On screen: always listed, even when the game ended or the list dropped the link.
            val onScreen = shown.map { choice(it) }
            onScreen + feed.filter { it.isBroadcast && !it.webPage }
                .filter { e -> shown.none { it.id == e.id || it.streamUrl == e.streamUrl } }
                .map(::choice)
                .filter { it.game?.state != GameState.Final }
                .sortedWith(
                    compareByDescending<Choice> { it.mine }
                        .thenByDescending { it.game?.state == GameState.Live }
                        .thenBy { it.game == null },
                )
        }
        // Right away from what the screen already has (the stream list in memory, the scores from
        // its last 15-s check); fetching every league first, with 3-4 streams downloading, took
        // 10-15 s on the TV. Then once more with fresh data.
        val cachedFeed = LiveSportsFeedRepository.cachedEvents()
        if (cachedFeed.isNotEmpty() && knownGames != null) value = build(cachedFeed, knownGames)
        val feed = (LiveSportsFeedRepository.events() as? LiveFeedResult.Loaded)?.events.orEmpty()
        val games = knownGames ?: Sports.games()
        value = build(feed, games)
    }
    val first = remember { FocusRequester() }
    LaunchedEffect(choices != null) { if (!choices.isNullOrEmpty()) runCatching { first.requestFocus() } }

    Column(
        Modifier
            .fillMaxHeight()
            .width(560.dp)
            .background(Color(0xFF0B0B0D))
            .padding(start = 32.dp, end = 32.dp, top = 36.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text("Games on screen", style = MaterialTheme.typography.headlineSmall, color = Color.White)
        Text(
            "${boxes.size} of ${MediaDataSources.MAX_MULTI_VIEW}. ${Keys.OK} adds or removes a game. ${Keys.BACK} when you're done.",
            style = MaterialTheme.typography.bodySmall,
            color = Color.White.copy(alpha = 0.6f),
        )
        Spacer(Modifier.height(10.dp))
        val list = choices
        when {
            list == null -> Spinner(Modifier.padding(top = 24.dp).align(Alignment.CenterHorizontally))
            list.isEmpty() -> Text("No live streams in the list right now.", style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.7f))
            else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 8.dp, horizontal = 4.dp)) {
                itemsIndexed(list, key = { _, c -> c.event.id + c.event.streamUrl }) { index, c ->
                    val slot = boxes.indexOfFirst { it.event.id == c.event.id || it.event.streamUrl == c.event.streamUrl }
                    val action = when {
                        slot >= 0 && boxes.size > 1 -> "Box ${slot + 1}. ${Keys.OK} removes it"
                        slot >= 0 -> "On screen"
                        boxes.size < MediaDataSources.MAX_MULTI_VIEW -> "${Keys.OK} adds it"
                        else -> "${Keys.OK} swaps it into box ${active + 1}"
                    }
                    ChoiceRow(c, onScreen = slot >= 0, action = action, modifier = if (index == 0) Modifier.focusRequester(first) else Modifier) { onPick(c) }
                }
            }
        }
    }
}

@Composable
private fun ChoiceRow(c: Choice, onScreen: Boolean, action: String, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    val g = c.game
    Card(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().onFocusChanged { if (it.isFocused) SoundFx.move() },
        shape = CardDefaults.shape(shape),
        // No grow-on-focus animation (each of its frames redraws the row); the border shows focus.
        scale = CardDefaults.scale(focusedScale = 1f),
        colors = CardDefaults.colors(
            containerColor = if (onScreen) Color.White.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.05f),
            focusedContainerColor = Color.White.copy(alpha = 0.24f),
        ),
        border = CardDefaults.border(
            border = if (onScreen) Border(BorderStroke(2.dp, Hub.Red), shape = shape) else Border.None,
            focusedBorder = Border(BorderStroke(2.dp, Color.White), shape = shape),
        ),
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    (if (c.mine) "★ " else "") + (g?.let { "${it.away.shortName} vs ${it.home.shortName}" } ?: c.event.title),
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val sub = when {
                    g == null -> c.event.category
                    g.state == GameState.Live -> "${g.away.abbr} ${g.away.score.orEmpty()}  ${g.home.abbr} ${g.home.score.orEmpty()}   ${g.detail}"
                    else -> g.detail
                }
                Text(sub, style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.65f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(12.dp))
            Text(action, style = MaterialTheme.typography.labelMedium, color = if (onScreen) Color.White else Color.White.copy(alpha = 0.6f), maxLines = 1)
        }
    }
}

/**
 * The grid for 1 to 4 boxes on a 16:9 screen (1 fills it):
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
@Composable
private fun Tile(
    event: LiveEvent,
    player: StreamPlayer,
    focused: Boolean,
    showFocus: Boolean,
    moving: Boolean,
    buffering: Boolean,
    failed: Boolean,
    onBreak: Boolean,
    /** This box's sound is the one playing. */
    heard: Boolean,
    /** Full screen and on a break: muted. */
    quiet: Boolean,
    game: Game?,
    canRemove: Boolean,
    enabled: Boolean,
    modifier: Modifier,
    onFocused: () -> Unit,
    onOk: () -> Unit,
    onLongPress: () -> Unit,
) {
    // A held OK repeats key-downs; once it's been down half a second it's a long press, and the
    // key-up that ends it shouldn't also count as a click.
    var downAt by remember { mutableLongStateOf(0L) }
    var heldHandled by remember { mutableStateOf(false) }
    val self = remember { FocusRequester() }
    Box(
        modifier
            .background(Color.Black)
            .onFocusChanged { if (it.isFocused) onFocused() }
            .onKeyEvent { e ->
                val ok = e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter
                if (ok) {
                    val now = System.currentTimeMillis()
                    when {
                        e.type == KeyEventType.KeyDown && downAt == 0L -> downAt = now
                        e.type == KeyEventType.KeyDown && !heldHandled && now - downAt >= 500 -> { heldHandled = true; onLongPress() }
                        e.type == KeyEventType.KeyUp -> {
                            if (!heldHandled) onOk()
                            heldHandled = false
                            downAt = 0L
                        }
                    }
                }
                ok
            }
            .focusRequester(self)
            .focusable(enabled)
            // Mouse (desktop app): click a box to hear it, click it again for full screen (or back
            // to the grid); press and hold to pick it up and move it.
            .pointerInput(enabled, focused) {
                if (!enabled) return@pointerInput
                detectTapGestures(
                    onTap = { if (focused) onOk() else runCatching { self.requestFocus() } },
                    onLongPress = { runCatching { self.requestFocus() }; onLongPress() },
                )
            },
    ) {
        MediaDataSources.VideoSurface(player, Modifier.fillMaxSize())

        when {
            failed -> Column(
                Modifier.align(Alignment.Center).background(Color.Black.copy(alpha = 0.75f), RoundedCornerShape(12.dp)).padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val over = game?.state == GameState.Final
                Text(if (over) "Game over" else "This stream stopped", style = MaterialTheme.typography.titleSmall, color = Color.White)
                val then = if (canRemove) "${Keys.HOLD_OK} to remove" else "${Keys.BACK} to leave"
                Text(
                    when {
                        over && !canRemove -> "${Keys.BACK} to leave"
                        focused -> "${Keys.OK} to try again  ·  $then"
                        else -> "Move here: ${Keys.OK} to retry  ·  $then"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = Hub.TextDim,
                )
            }
            buffering -> Spinner(Modifier.align(Alignment.Center))
        }

        // Each box's game score, small, in its top corner.
        game?.let { g -> ScoreBug(g, Modifier.align(Alignment.TopEnd), compact = true) }

        // Commercial break, and where the sound is: "On break" on a box that's on one; a sound tag
        // on the box you hear when it isn't the one you're on (sound moved during your box's break).
        if (!moving && !failed && (onBreak || (heard && !focused))) {
            Row(Modifier.align(Alignment.TopStart).padding(8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (onBreak) {
                    Text(
                        if (quiet) "Commercial · sound off" else "On break",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White,
                        modifier = Modifier.background(Color.Black.copy(alpha = 0.75f), RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
                if (heard && !focused) {
                    Text(
                        "♪ Sound",
                        style = MaterialTheme.typography.labelMedium,
                        color = Hub.Ink,
                        modifier = Modifier.background(Hub.Gold, RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }
        }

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
