package com.grant.freestreaminghub.ui.settings

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.grant.freestreaminghub.data.AppPrefs
import com.grant.freestreaminghub.ui.components.SoundFx
import com.grant.freestreaminghub.ui.theme.Hub

/** Display & sound: a list of rows. OK flips a switch or steps to the next option. */
@Composable
fun DisplaySettings(prefs: AppPrefs, onChange: ((AppPrefs) -> AppPrefs) -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier.verticalScroll(rememberScrollState()).padding(top = 40.dp, bottom = 40.dp, end = 48.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Display & sound", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(bottom = 8.dp))
        SettingRow("Display size", "How big text and cards are on the TV", value = prefs.displaySize.label) { onChange { it.copy(displaySize = it.displaySize.next()) } }
        SettingRow("Betting lines & picks", "Odds, leans and expert picks (Picks tab, Top picks, game pages)", on = prefs.showBetting) { onChange { it.copy(showBetting = !it.showBetting) } }
        SettingRow("UI sounds", "Soft clicks as you move and select", on = prefs.uiSounds) { onChange { it.copy(uiSounds = !it.uiSounds) } }
        SettingRow("Mute commercials", "A full-screen stream goes quiet during breaks and comes back with the game", on = prefs.muteCommercials) { onChange { it.copy(muteCommercials = !it.muteCommercials) } }
        SettingRow("Multi-View: sound follows the game", "When the game you hear goes to a break, you hear one that's on, then go back", on = prefs.soundFollowsGame) { onChange { it.copy(soundFollowsGame = !it.soundFollowsGame) } }
    }
}

private inline fun <reified T : Enum<T>> T.next(): T {
    val all = enumValues<T>()
    return all[(ordinal + 1) % all.size]
}

/** One setting: label (and an optional hint) on the left; a switch or the current value on the right. */
@Composable
private fun SettingRow(label: String, hint: String? = null, on: Boolean? = null, value: String? = null, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Surface(
        onClick = { SoundFx.select(); onClick() },
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) SoundFx.move()
            },
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(14.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Hub.Surface,
            contentColor = Hub.Text,
            focusedContainerColor = Hub.Text,
            focusedContentColor = Hub.Ink,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f),
    ) {
        Row(Modifier.padding(horizontal = 22.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.titleSmall)
                hint?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = if (focused) Hub.Ink.copy(alpha = 0.6f) else Hub.TextFaint) }
            }
            when {
                on != null -> Switch(on)
                value != null -> Text("$value  ›", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold))
            }
        }
    }
}

/** A small drawn on/off switch; the knob slides and the track turns mint when on. */
@Composable
private fun Switch(on: Boolean) {
    val x by animateDpAsState(if (on) 20.dp else 0.dp, tween(180), label = "knob")
    val track by animateColorAsState(if (on) Hub.Mint else Hub.TextFaint.copy(alpha = 0.5f), tween(180), label = "track")
    Box(Modifier.size(width = 46.dp, height = 26.dp).background(track, RoundedCornerShape(50)).padding(3.dp)) {
        Box(Modifier.offset(x = x).size(20.dp).background(Color.White, CircleShape))
    }
}
