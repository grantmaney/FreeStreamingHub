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
import com.grant.freestreaminghub.ui.theme.themeTopBar
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import kotlinx.coroutines.delay

enum class Tab(val label: String) { Home("Home"), Scores("Scores"), Picks("Picks"), Schedule("Schedule"), Settings("Settings") }

/**
 * Hub Sports' main screen: a top bar (Home · Scores · Picks · Schedule · Settings, the live-game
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

    val liveCount = state.games.count { it.state == GameState.Live }
    HubBackground {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .themeTopBar()
                    .padding(start = 56.dp, end = 56.dp, top = 22.dp, bottom = 10.dp)
                    .onFocusChanged { barHasFocus = it.hasFocus },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Wordmark()
                // "hub sports" lockup: the same lower case as the wordmark, lighter and dimmer.
                Text("sports", style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Normal, letterSpacing = (-0.5).sp), color = Hub.BarTextDim, modifier = Modifier.padding(start = 8.dp))
                Spacer(Modifier.width(24.dp))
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
                    Tab.Scores -> ScoresTab(viewModel, onGame)
                    Tab.Picks -> PicksTab(viewModel, onGame)
                    Tab.Schedule -> ScheduleTab(viewModel, onGame)
                    Tab.Settings -> SettingsScreen()
                }
            }
        }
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
