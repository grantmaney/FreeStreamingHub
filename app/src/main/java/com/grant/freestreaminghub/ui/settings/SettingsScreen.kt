package com.grant.freestreaminghub.ui.settings

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.grant.freestreaminghub.BuildConfig
import com.grant.freestreaminghub.HubApp
import com.grant.freestreaminghub.data.AppPrefs
import com.grant.freestreaminghub.data.ThemeId
import com.grant.freestreaminghub.ui.components.SoundFx
import com.grant.freestreaminghub.ui.theme.Hub
import com.grant.freestreaminghub.ui.theme.themeCardDecor
import kotlinx.coroutines.launch

private enum class Section(val title: String) { Teams("Sports teams"), Theme("Theme"), Display("Display & sound"), About("About") }

/**
 * Settings: a menu on the left (moving onto an item shows it on the right) and the section.
 * Sports teams to follow, display and sound, and credits.
 */
@Composable
fun SettingsScreen() {
    val scope = rememberCoroutineScope()
    val prefs by HubApp.settings.prefs.collectAsStateWithLifecycle(AppPrefs())
    val teams by HubApp.settings.favoriteTeams.collectAsStateWithLifecycle(emptySet())
    var section by rememberSaveable { mutableStateOf(Section.Teams) }
    val railItems = remember { Section.entries.associateWith { FocusRequester() } }

    Row(Modifier.fillMaxSize()) {
        SectionRail(section, teams.size, if (prefs.theme == ThemeId.Team) prefs.teamTheme?.shortName ?: "Team" else prefs.theme.label, railItems, onSection = { section = it })
        AnimatedContent(
            targetState = section,
            transitionSpec = { (fadeIn(tween(220)) + slideInVertically(tween(260)) { it / 24 }) togetherWith fadeOut(tween(120)) },
            label = "section",
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                // Light themes (Stardew): the settings sit on a framed parchment panel, like the game's menus.
                .then(
                    if (Hub.IsLight) Modifier.padding(top = 16.dp, bottom = 24.dp, end = 24.dp).background(Hub.Surface.copy(alpha = 0.96f)).themeCardDecor().padding(start = 8.dp)
                    else Modifier,
                )
                // Left out of a section always goes to the menu (its own item), never up to the
                // top bar: in the team grid the bar was "closer" and stole focus.
                .focusProperties {
                    onExit = {
                        if (requestedFocusDirection == FocusDirection.Left && railItems.getValue(section).requestFocus()) cancelFocusChange()
                    }
                }
                .focusGroup(),
        ) { sec ->
            when (sec) {
                Section.Teams -> TeamsSettings(Modifier.padding(start = 24.dp))
                Section.Theme -> ThemeSettings(
                    prefs.theme, prefs.teamTheme?.name, teams,
                    { id, team -> scope.launch { HubApp.settings.updatePrefs { it.copy(theme = id, teamTheme = team) } } },
                    Modifier.padding(start = 24.dp),
                )
                Section.Display -> DisplaySettings(prefs, { change -> scope.launch { HubApp.settings.updatePrefs(change) } }, Modifier.padding(start = 24.dp))
                Section.About -> About()
            }
        }
    }
}

/**
 * Left-hand menu. Moving focus onto an item switches the right side to it, and coming back
 * left from the right side always lands on the current section.
 */
@Composable
private fun SectionRail(current: Section, teamCount: Int, themeName: String, items: Map<Section, FocusRequester>, onSection: (Section) -> Unit) {
    Column(
        Modifier
            .width(300.dp)
            .fillMaxHeight()
            .background(Brush.horizontalGradient(listOf(Hub.Surface.copy(alpha = 0.6f), Color.Transparent)))
            .padding(start = 48.dp, end = 28.dp, top = 36.dp)
            // Coming in from the right lands on the open section, not whichever item is level with you.
            .focusProperties { onEnter = { if (items.getValue(current).requestFocus()) cancelFocusChange() } }
            .focusGroup(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Section.entries.forEach { s ->
            val sub = when (s) {
                Section.Teams -> if (teamCount == 0) "Follow your teams" else "$teamCount followed"
                Section.Theme -> themeName
                Section.Display -> "Display size, betting, sounds"
                Section.About -> "Credits and version"
            }
            RailItem(s.title, sub, selected = s == current, onFocused = { onSection(s) }, modifier = Modifier.focusRequester(items.getValue(s)))
        }
    }
}

@Composable
private fun RailItem(title: String, subtitle: String?, selected: Boolean, onFocused: () -> Unit, modifier: Modifier = Modifier) {
    var focused by remember { mutableStateOf(false) }
    Surface(
        onClick = onFocused, // the desktop app's mouse opens a section by clicking it
        modifier = modifier
            .fillMaxWidth()
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) {
                    SoundFx.move()
                    if (!com.grant.freestreaminghub.ui.components.PointerFocus.fromPointer()) onFocused()
                }
            },
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(14.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) Hub.SurfaceHigh else Color.Transparent,
            contentColor = if (selected) Hub.Text else Hub.TextDim,
            focusedContainerColor = Hub.Text,
            focusedContentColor = Hub.Ink,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.03f),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 12.dp)) {
            // A mint tick on the left marks the open section.
            Box(
                Modifier
                    .padding(start = 8.dp, end = 12.dp)
                    .size(width = 4.dp, height = 30.dp)
                    .background(if (selected && !focused) Hub.Mint else Color.Transparent, RoundedCornerShape(2.dp)),
            )
            Column {
                Text(title, style = MaterialTheme.typography.titleMedium)
                subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = if (focused) Hub.Ink.copy(alpha = 0.6f) else Hub.TextFaint) }
            }
        }
    }
}

/** Credits for every data source the app uses. */
@Composable
private fun About() {
    Column(
        Modifier.padding(start = 24.dp, top = 40.dp, end = 48.dp).widthIn(max = 720.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("About", style = MaterialTheme.typography.headlineSmall)
        Text("Hub Sports · version ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.titleSmall, color = Hub.TextDim)
        Spacer(Modifier.height(6.dp))
        listOf(
            "Scores, schedules, standings and game data from ESPN (espn.com). Team logos © their teams.",
            "Sportsbook lines from Action Network (DraftKings, FanDuel, BetMGM, BetRivers).",
            "Expert picks from CBS Sports; bettor consensus, computer picks, trends and prediction-market odds from Covers and OddsShark.",
            "Picks and lines are for entertainment. 21+. Gambling problem? Call 1-800-GAMBLER.",
            "Live streams come from your own stream list.",
            "Fonts: Manrope, Pixelify Sans, Orbitron, Anton, Graduate, Bebas Neue, Alfa Slab One, Barlow Condensed and Teko (SIL Open Font License).",
            "Themes are fan-made tributes with original art and sounds, not affiliated with ConcernedApe, Lucasfilm or any league or team. Team colors and logos come from ESPN.",
        ).forEach { Text(it, style = MaterialTheme.typography.bodyMedium, color = Hub.TextFaint) }
    }
}
