package com.grant.freestreaminghub.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.grant.freestreaminghub.data.TeamThemeSpec
import com.grant.freestreaminghub.data.Sports
import com.grant.freestreaminghub.data.League
import androidx.compose.ui.text.font.FontSynthesis
import androidx.compose.ui.graphics.luminance
import androidx.compose.runtime.produceState
import androidx.compose.runtime.getValue
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.grant.freestreaminghub.data.ThemeId
import com.grant.freestreaminghub.ui.components.SoundFx
import com.grant.freestreaminghub.ui.theme.Hub
import com.grant.freestreaminghub.ui.theme.ThemeBackdrop
import com.grant.freestreaminghub.ui.theme.bodyFontFor
import com.grant.freestreaminghub.ui.theme.fontFor
import com.grant.freestreaminghub.ui.theme.paletteFor

/**
 * Themes: one card per theme, each a small live preview (its background, its font, its colors).
 * Built-in themes first, then a theme for every team you follow (its league's look in the
 * team's colors). OK applies it. Themes only change looks and sounds; the app works the same.
 */
@Composable
fun ThemeSettings(current: ThemeId, currentTeam: String?, followed: Set<String>, onPick: (ThemeId, TeamThemeSpec?) -> Unit, modifier: Modifier = Modifier) {
    // Each followed team's colors and logo come from ESPN's team lists (cached after the first look).
    val teams by produceState<List<TeamThemeSpec>?>(null, followed) {
        value = followed.sorted().mapNotNull { name ->
            League.entries.firstNotNullOfOrNull { l -> Sports.teams(l)?.firstOrNull { it.name == name }?.let { TeamThemeSpec.of(it, l) } }
        }
    }
    Column(
        modifier.verticalScroll(rememberScrollState()).padding(top = 40.dp, bottom = 40.dp, end = 48.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Theme", style = MaterialTheme.typography.headlineSmall, color = Hub.Heading)
        Text("Backgrounds, colors, fonts and sounds. Everything else works the same.", style = MaterialTheme.typography.bodyMedium, color = Hub.TextDim)
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp), modifier = Modifier.padding(top = 8.dp)) {
            listOf(ThemeId.Default, ThemeId.Stardew, ThemeId.StarWars).forEach { id ->
                ThemeCard(id, null, id.label, id.tagline, selected = id == current, modifier = Modifier.weight(1f)) {
                    SoundFx.setTheme(id, null) // hear the new theme right away
                    onPick(id, null)
                }
            }
        }
        Text("Your teams", style = MaterialTheme.typography.titleLarge, color = Hub.Heading, modifier = Modifier.padding(top = 18.dp))
        val list = teams
        when {
            followed.isEmpty() -> Text("Follow a team in Sports teams and its theme shows up here.", style = MaterialTheme.typography.bodyMedium, color = Hub.TextDim)
            list == null -> Text("Loading your teams\u2026", style = MaterialTheme.typography.bodyMedium, color = Hub.TextDim)
            else -> LazyRow(horizontalArrangement = Arrangement.spacedBy(20.dp), contentPadding = PaddingValues(vertical = 8.dp, horizontal = 4.dp)) {
                items(list, key = { it.name }) { t ->
                    ThemeCard(
                        ThemeId.Team, t, t.shortName, "${t.league.label}: ${leagueLook(t.league)}",
                        selected = current == ThemeId.Team && currentTeam == t.name,
                        modifier = Modifier.width(330.dp),
                    ) {
                        SoundFx.setTheme(ThemeId.Team, t.league)
                        onPick(ThemeId.Team, t)
                    }
                }
            }
        }
    }
}

/** What each league's template looks and sounds like, for the card's caption. */
private fun leagueLook(l: League) = when (l) {
    League.NHL -> "ice rink, stick taps"
    League.NFL -> "gridiron, ref whistle"
    League.CFB -> "gridiron, varsity letters"
    League.NBA, League.WNBA, League.CBB -> "hardwood, sneaker squeaks"
    League.MLB -> "diamond, bat crack"
    League.MLS, League.EPL -> "pitch, whistle"
}

@Composable
private fun ThemeCard(id: ThemeId, team: TeamThemeSpec?, title: String, tagline: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val p = paletteFor(id, team)
    val font = fontFor(id, team?.league)
    val body = bodyFontFor(id)
    val shape = RoundedCornerShape(18.dp)
    Card(
        onClick = { onClick(); SoundFx.select() },
        modifier = modifier.height(290.dp).onFocusChanged { if (it.isFocused) SoundFx.move() },
        shape = CardDefaults.shape(shape),
        scale = CardDefaults.scale(focusedScale = 1.04f),
        border = CardDefaults.border(
            border = if (selected) Border(BorderStroke(3.dp, Hub.Mint), shape = shape) else Border.None,
            focusedBorder = Border(BorderStroke(3.dp, if (selected) Hub.Mint else Hub.Focus), shape = shape),
        ),
        colors = CardDefaults.colors(containerColor = p.ink),
    ) {
        Box(Modifier.fillMaxSize().clip(shape)) {
            ThemeBackdrop(id, animated = false, team = team)
            Column(Modifier.fillMaxSize().padding(18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("hub", style = TextStyle(fontFamily = font, fontWeight = FontWeight.ExtraBold, fontSize = 26.sp, fontSynthesis = FontSynthesis.None), color = p.text)
                    Box(Modifier.padding(start = 3.dp, top = 8.dp).size(7.dp).background(p.violet, CircleShape))
                    Spacer(Modifier.weight(1f))
                    if (selected) {
                        Text(
                            "\u2713 In use",
                            style = TextStyle(fontFamily = body, fontWeight = FontWeight.Bold, fontSize = 11.sp),
                            color = if (p.mint.luminance() > 0.4f) Color.Black else Color.White,
                            modifier = Modifier.background(p.mint, RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 3.dp),
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                // A mini score card in the theme's colors.
                Column(
                    Modifier.fillMaxWidth().background(p.surface.copy(alpha = 0.92f), RoundedCornerShape(10.dp)).padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        "Q3 4:12",
                        style = TextStyle(fontFamily = body, fontWeight = FontWeight.Bold, fontSize = 10.sp),
                        color = Color.White,
                        modifier = Modifier.background(p.red, RoundedCornerShape(50)).padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                    Row { Text(team?.shortName ?: "Home", style = TextStyle(fontFamily = body, fontWeight = FontWeight.Bold, fontSize = 16.sp), color = p.text, modifier = Modifier.weight(1f), maxLines = 1); Text("24", style = TextStyle(fontFamily = body, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp), color = p.text) }
                    Row { Text("Away", style = TextStyle(fontFamily = body, fontWeight = FontWeight.SemiBold, fontSize = 16.sp), color = p.textFaint, modifier = Modifier.weight(1f)); Text("17", style = TextStyle(fontFamily = body, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp), color = p.textFaint) }
                }
                Spacer(Modifier.height(10.dp))
                // Stardew's name sits on the grass in the preview, so on a parchment plate.
                Column(if (id == ThemeId.Stardew) Modifier.background(p.surface.copy(alpha = 0.92f)).padding(horizontal = 8.dp, vertical = 4.dp) else Modifier) {
                    Text(title, style = TextStyle(fontFamily = font, fontWeight = FontWeight.Bold, fontSize = 22.sp, fontSynthesis = FontSynthesis.None), color = if (id == ThemeId.Stardew) p.text else p.heading, maxLines = 1)
                    Text(tagline, style = TextStyle(fontFamily = body, fontSize = 12.sp), color = if (id == ThemeId.Stardew) p.text else p.textDim, maxLines = 2)
                }
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(p.violet, p.red, p.surfaceHigh, p.text).forEach { c -> Box(Modifier.size(14.dp).background(c, CircleShape)) }
                }
            }
        }
    }
}
