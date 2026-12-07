package com.grant.freestreaminghub.ui.sports

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.grant.freestreaminghub.data.Game
import com.grant.freestreaminghub.data.GameState
import com.grant.freestreaminghub.data.LiveEvent
import com.grant.freestreaminghub.ui.components.HubBackground
import com.grant.freestreaminghub.ui.components.NavItem
import com.grant.freestreaminghub.ui.components.Wordmark
import com.grant.freestreaminghub.ui.settings.SettingsScreen
import com.grant.freestreaminghub.ui.theme.Hub
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class Tab(val label: String) { Home("Home"), Schedule("Schedule"), Picks("Picks"), Settings("Settings") }

/**
 * The main screen: a top bar (Home · Schedule · Picks · Settings, the live-game
 * count, a clock) over the chosen tab. Moving along the bar switches tabs, like Google TV's own
 * bar. All tabs share one [SportsViewModel], so switching is instant and nothing loads twice.
 *
 * Back: from a tab's content, back up to the bar; from another tab, to Home; from Home, out.
 * Up from the top of a tab's content always lands on that tab in the bar (not whichever bar item
 * happens to be closest, which would switch tabs).
 */
@Composable
fun MainScreen(
    onGame: (Game) -> Unit,
    onPlayStream: (LiveEvent) -> Unit,
    onMultiView: (List<LiveEvent>) -> Unit,
    viewModel: SportsViewModel = viewModel { SportsViewModel() },
) {
    // Fresh scores, streams and picks only while this screen is showing.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(viewModel) { lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { viewModel.keepFresh() } }
    val state by viewModel.state.collectAsStateWithLifecycle()

    var tab by rememberSaveable { mutableStateOf(Tab.Home) }
    val navFocus = remember { Tab.entries.associateWith { FocusRequester() } }
    var barHasFocus by remember { mutableStateOf(false) }
    // First open: start on the bar's Home item.
    var started by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!started) {
            runCatching { navFocus.getValue(Tab.Home).requestFocus() }
            started = true
        }
    }

    BackHandler(enabled = !barHasFocus && !state.picking) { runCatching { navFocus.getValue(tab).requestFocus() } }
    BackHandler(enabled = barHasFocus && tab != Tab.Home) {
        tab = Tab.Home
        runCatching { navFocus.getValue(Tab.Home).requestFocus() }
    }

    // In-app updates: look when the app opens and every 6 hours while it's on; coming back from
    // Android's "install unknown apps" screen picks up where the update left off.
    LaunchedEffect(Unit) {
        while (true) {
            com.grant.freestreaminghub.data.Updates.check()
            delay(6 * 60 * 60_000L)
        }
    }
    val updateScope = androidx.compose.runtime.rememberCoroutineScope()
    val install: (com.grant.freestreaminghub.data.UpdateInfo) -> Unit = { info -> updateScope.launch { com.grant.freestreaminghub.data.Updates.install(info) } }
    LaunchedEffect(Unit) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            com.grant.freestreaminghub.data.Updates.retryAfterPermission()?.let(install)
        }
    }
    val update by com.grant.freestreaminghub.data.Updates.state.collectAsStateWithLifecycle()
    val dismissedUpdate by com.grant.freestreaminghub.data.Updates.dismissed.collectAsStateWithLifecycle()
    val showUpdate = when (val u = update) {
        is com.grant.freestreaminghub.data.Updates.State.Available -> dismissedUpdate != u.info.versionCode
        com.grant.freestreaminghub.data.Updates.State.Idle -> false
        else -> true
    }
    // First start: the tour (once; Settings > About shows it again).
    val welcomeSeen by com.grant.freestreaminghub.HubApp.settings.welcomeSeen.collectAsStateWithLifecycle(true)
    val showWelcome = !welcomeSeen && !showUpdate
    val tour = remember { tourSteps(onPc = !com.grant.freestreaminghub.data.AppInstaller.supported) }
    var tourStep by remember { mutableStateOf(0) }
    // Each stop shows its tab behind the card.
    LaunchedEffect(showWelcome, tourStep) { if (showWelcome) tab = tour[tourStep].tab }
    var focusTeams by remember { mutableStateOf(0) }
    // "Pick my teams": once the card is gone (its focus fell to the bar's Home), go to Settings.
    // Focusing the Settings tab opens it; SettingsScreen then puts the focus on Sports teams.
    LaunchedEffect(focusTeams) {
        if (focusTeams > 0) {
            delay(150)
            tab = Tab.Settings
            runCatching { navFocus.getValue(Tab.Settings).requestFocus() }
        }
    }

    val liveCount = state.games.count { it.state == GameState.Live }
    HubBackground {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 56.dp, end = 56.dp, top = 22.dp, bottom = 10.dp)
                    .onFocusChanged { barHasFocus = it.hasFocus },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Wordmark()
                Spacer(Modifier.width(32.dp))
                Tab.entries.forEach { t ->
                    NavItem(
                        t.label,
                        onClick = { tab = t },
                        selected = tab == t,
                        modifier = Modifier
                            .focusRequester(navFocus.getValue(t))
                            .onFocusChanged { if (it.isFocused && !com.grant.freestreaminghub.ui.components.PointerFocus.fromPointer()) tab = t },
                    )
                }
                Spacer(Modifier.weight(1f))
                // A quiet count (a red dot, not a red pill): the cards below carry the live tags.
                if (liveCount > 0) {
                    Box(Modifier.size(8.dp).background(Hub.Red, CircleShape))
                    Spacer(Modifier.width(7.dp))
                    Text("$liveCount live", style = MaterialTheme.typography.titleMedium, color = Hub.BarText)
                    Spacer(Modifier.width(20.dp))
                }
                Clock()
            }
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .focusProperties {
                        onExit = {
                            if (requestedFocusDirection == FocusDirection.Up && navFocus.getValue(tab).requestFocus()) cancelFocusChange()
                        }
                    }
                    .focusGroup(),
            ) {
                when (tab) {
                    Tab.Home -> HomeTab(viewModel, onGame, onPlayStream, onMultiView)
                    Tab.Picks -> PicksTab(viewModel, onGame)
                    Tab.Schedule -> ScheduleTab(viewModel, onGame)
                    Tab.Settings -> SettingsScreen(focusTeams)
                }
            }
        }
        if (showUpdate) UpdatePrompt(update, install)
        else if (showWelcome) TourCard(
            tour,
            tourStep,
            onStep = { tourStep = it },
            onPickTeams = {
                updateScope.launch { com.grant.freestreaminghub.HubApp.settings.setWelcomeSeen() }
                tourStep = 0
                focusTeams++
            },
            onSkip = {
                updateScope.launch { com.grant.freestreaminghub.HubApp.settings.setWelcomeSeen() }
                tourStep = 0
                tab = Tab.Home
                runCatching { navFocus.getValue(Tab.Home).requestFocus() }
            },
        )
    }
}

/** Time of day, updated every 15 s. */
@Composable
private fun Clock() {
    var now by remember { mutableStateOf(java.time.LocalTime.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(15_000)
            now = java.time.LocalTime.now()
        }
    }
    Text(
        now.format(java.time.format.DateTimeFormatter.ofPattern("h:mm")),
        // Digits in the data font: themed display fonts have hard-to-read numerals.
        style = MaterialTheme.typography.titleLarge.copy(fontFamily = Hub.Body, fontFeatureSettings = "tnum"),
        color = Hub.BarTextDim,
    )
}
