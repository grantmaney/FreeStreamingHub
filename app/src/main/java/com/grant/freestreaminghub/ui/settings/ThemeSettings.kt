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
 * OK applies it. Themes only change looks and sounds; the app works the same in all of them.
 */
@Composable
fun ThemeSettings(current: ThemeId, onPick: (ThemeId) -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier.verticalScroll(rememberScrollState()).padding(top = 40.dp, bottom = 40.dp, end = 48.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Theme", style = MaterialTheme.typography.headlineSmall)
        Text("Backgrounds, colors, fonts and sounds. Everything else works the same.", style = MaterialTheme.typography.bodyMedium, color = Hub.TextDim)
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp), modifier = Modifier.padding(top = 8.dp)) {
            ThemeId.entries.forEach { id ->
                ThemeCard(id, selected = id == current, modifier = Modifier.weight(1f)) {
                    SoundFx.theme = id // hear the new theme right away
                    onPick(id)
                }
            }
        }
    }
}

@Composable
private fun ThemeCard(id: ThemeId, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val p = paletteFor(id)
    val font = fontFor(id)
    val body = bodyFontFor(id)
    val shape = RoundedCornerShape(18.dp)
    Card(
        onClick = { onClick(); SoundFx.select() },
        modifier = modifier.height(300.dp).onFocusChanged { if (it.isFocused) SoundFx.move() },
        shape = CardDefaults.shape(shape),
        scale = CardDefaults.scale(focusedScale = 1.04f),
        border = CardDefaults.border(
            border = if (selected) Border(BorderStroke(3.dp, Hub.Mint), shape = shape) else Border.None,
            focusedBorder = Border(BorderStroke(3.dp, if (selected) Hub.Mint else Hub.Text), shape = shape),
        ),
        colors = CardDefaults.colors(containerColor = p.ink),
    ) {
        Box(Modifier.fillMaxSize().clip(shape)) {
            ThemeBackdrop(id, animated = false)
            Column(Modifier.fillMaxSize().padding(18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("hub", style = TextStyle(fontFamily = font, fontWeight = FontWeight.ExtraBold, fontSize = 26.sp), color = p.text)
                    Box(Modifier.padding(start = 3.dp, top = 8.dp).size(7.dp).background(p.violet, CircleShape))
                    Spacer(Modifier.weight(1f))
                    if (selected) {
                        Text(
                            "✓ In use",
                            style = TextStyle(fontFamily = font, fontWeight = FontWeight.Bold, fontSize = 11.sp),
                            color = Color.Black,
                            modifier = Modifier.background(p.mint, RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 3.dp),
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                // A mini score card in the theme's colors.
                Column(
                    Modifier.fillMaxWidth().background(p.surface.copy(alpha = 0.9f), RoundedCornerShape(12.dp)).padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        "Q3 4:12",
                        style = TextStyle(fontFamily = body, fontWeight = FontWeight.Bold, fontSize = 10.sp),
                        color = Color.White,
                        modifier = Modifier.background(p.red, RoundedCornerShape(50)).padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                    Row { Text("Home", style = TextStyle(fontFamily = font, fontSize = 15.sp), color = p.text, modifier = Modifier.weight(1f)); Text("24", style = TextStyle(fontFamily = body, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp), color = p.text) }
                    Row { Text("Away", style = TextStyle(fontFamily = font, fontSize = 15.sp), color = p.textFaint, modifier = Modifier.weight(1f)); Text("17", style = TextStyle(fontFamily = body, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp), color = p.textFaint) }
                }
                Spacer(Modifier.height(10.dp))
                Text(id.label, style = TextStyle(fontFamily = font, fontWeight = FontWeight.Bold, fontSize = 20.sp), color = p.text)
                Text(id.tagline, style = TextStyle(fontFamily = font, fontSize = 12.sp), color = p.textDim, maxLines = 2)
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(p.violet, p.red, p.surfaceHigh, p.text).forEach { c -> Box(Modifier.size(14.dp).background(c, CircleShape)) }
                }
            }
        }
    }
}
