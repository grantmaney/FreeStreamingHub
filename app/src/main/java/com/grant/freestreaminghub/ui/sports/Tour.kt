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
 * The PC app says "Enter" where the TV says "OK". Keep it short (Grant: no obvious explanations).
 */
internal fun tourSteps(onPc: Boolean): List<TourStep> {
    val ok = if (onPc) "Enter" else "OK"
    return listOf(
        TourStep(Tab.Home, "Welcome to Sports LIVE", listOf(
            "Live scores, channels and streams for today's games.",
        )),
        TourStep(Tab.Home, "Home", listOf(
            "Games with a ▶ Stream tag play right here: press $ok.",
        )),
        TourStep(Tab.Home, "No ▶ Stream?", listOf(
            "Streams usually show up around game start. Until then, the game's page has buttons for the apps that carry it.",
        )),
        TourStep(Tab.Home, "Commercials", listOf(
            "Sound turns off during commercials and comes back with the game. Press Down to hear one anyway.",
        )),
        TourStep(Tab.Home, "Multi-View", listOf(
            "Watch up to 4 games at once: press Multi-View, pick the games, then Watch.",
            "You hear the box you're on. $ok makes it full screen; Up opens the games list.",
        )),
        TourStep(Tab.Schedule, "Schedule", listOf(
            "The next 7 days of games.",
        )),
        TourStep(Tab.Picks, "Picks", listOf(
            "Betting lines and the app's leans. Just for fun.",
        )),
        TourStep(Tab.Settings, "Your teams", listOf(
            "Your teams' games come first everywhere. Settings > About shows this tour again.",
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
