package com.grant.freestreaminghub.ui.sports

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.grant.freestreaminghub.ui.components.LogoMark
import com.grant.freestreaminghub.ui.components.SecondaryButton
import com.grant.freestreaminghub.ui.theme.Hub

/** One stop on the first-start tour: the tab shown behind the card, a title and a few lines. */
internal data class TourStep(val tab: Tab, val title: String, val lines: List<String>)

/**
 * The first-start tour (replaces the one-card welcome, 2026-12-06, for sharing with family): a
 * card low on the screen walks through the tabs while the app shows each one behind it, explains
 * streams, commercials and Multi-View, and ends on picking teams. Settings > About replays it.
 * The PC app says "Enter / Esc" where the TV says "OK / Back".
 */
internal fun tourSteps(onPc: Boolean): List<TourStep> {
    val ok = if (onPc) "Enter (or a click)" else "OK"
    val back = if (onPc) "Esc" else "Back"
    return listOf(
        TourStep(Tab.Home, "Welcome to Sports LIVE", listOf(
            "Every game today in one place: live scores, where each game is on TV, and streams you can watch right here.",
            "This quick tour shows you around. Press $ok for Next, or Skip tour any time.",
        )),
        TourStep(Tab.Home, "Home: what's on now", listOf(
            "Live games come first, one row per sport, with the score, the clock and the channel.",
            "A ▶ Stream tag means you can watch it here: move to the game and press $ok.",
            "Your teams' games get a big card at the top while they play.",
        )),
        TourStep(Tab.Home, "No ▶ Stream tag?", listOf(
            "The stream isn't up yet. They usually show up around kickoff, and the list updates itself every few minutes, so check back.",
            "Press $ok on the game anyway: its page has the score and stats, and buttons for the apps that carry it, like YouTube TV, ESPN or Peacock.",
        )),
        TourStep(Tab.Home, "While you watch", listOf(
            "$ok pauses and $back leaves. The stream runs a little behind live TV.",
            "During commercials the sound fades out by itself (\"Commercial · sound off\") and comes back with the game. Press Down to hear the commercial anyway.",
        )),
        TourStep(Tab.Home, "Multi-View: up to 4 games at once", listOf(
            "Press Multi-View at the top of Home, then press $ok on 2 to 4 games with a ▶ Stream, and choose Watch.",
            "Move between the boxes with the arrows: you hear the one you're on. $ok makes it full screen, $back goes back to all of them.",
            "Up from the top boxes opens the games list to add or swap games. When your game goes to a commercial, the sound moves to a game that's on.",
        )),
        TourStep(Tab.Schedule, "Schedule", listOf(
            "Today and the next week, one line per game, with start times and channels. Pick a sport at the top.",
        )),
        TourStep(Tab.Picks, "Picks", listOf(
            "Betting lines from the big sportsbooks and the app's strongest leans, with the reasons. Just for fun.",
        )),
        TourStep(Tab.Settings, "Settings", listOf(
            "Your teams, sound and display size. Settings > About can show this tour again.",
        )),
        TourStep(Tab.Settings, "Last step: your teams", listOf(
            "Follow your teams and their games come first everywhere, with a big card at the top while they play.",
            "You can change them any time in Settings > Sports teams.",
        )),
    )
}

@Composable
internal fun TourCard(
    steps: List<TourStep>,
    index: Int,
    onStep: (Int) -> Unit,
    onPickTeams: () -> Unit,
    onSkip: () -> Unit,
) {
    val step = steps[index]
    val last = index == steps.lastIndex
    val first = remember(index) { FocusRequester() }
    BackHandler { if (index > 0) onStep(index - 1) else onSkip() }
    LaunchedEffect(index) { runCatching { first.requestFocus() } }
    // Darker toward the bottom so the tab above stays visible.
    Box(
        Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.25f), 0.55f to Color.Black.copy(alpha = 0.45f), 1f to Color.Black.copy(alpha = 0.85f))),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            Modifier
                .padding(bottom = 40.dp)
                .width(760.dp)
                .background(Hub.Surface, RoundedCornerShape(24.dp))
                .padding(36.dp)
                .focusProperties { onExit = { cancelFocusChange() } }
                .focusGroup(),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LogoMark(Modifier.size(30.dp))
                Spacer(Modifier.width(14.dp))
                Text(step.title, style = MaterialTheme.typography.headlineSmall, color = Hub.Text, modifier = Modifier.weight(1f))
                // Where you are in the tour: one dot per step.
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    steps.indices.forEach { i ->
                        Box(Modifier.size(if (i == index) 9.dp else 7.dp).background(if (i == index) Hub.Text else Hub.TextFaint, CircleShape))
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            step.lines.forEach { Text(it, style = MaterialTheme.typography.bodyLarge, color = Hub.TextDim, modifier = Modifier.padding(bottom = 8.dp)) }
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                if (last) {
                    SecondaryButton("Pick my teams", onPickTeams, Modifier.focusRequester(first), primary = true)
                    SecondaryButton("Not now", onSkip)
                } else {
                    SecondaryButton("Next", { onStep(index + 1) }, Modifier.focusRequester(first), primary = true)
                    if (index > 0) SecondaryButton("Previous", { onStep(index - 1) })
                    SecondaryButton("Skip tour", onSkip)
                }
            }
        }
    }
}
