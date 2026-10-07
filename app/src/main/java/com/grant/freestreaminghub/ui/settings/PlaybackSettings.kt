package com.grant.freestreaminghub.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.grant.freestreaminghub.data.CaptionBackground
import com.grant.freestreaminghub.data.PlaybackPrefs
import com.grant.freestreaminghub.ui.theme.Hub
import com.grant.freestreaminghub.ui.theme.Manrope

/**
 * Player settings. Each pill shows its current value; OK steps to the next option
 * (e.g. Size: Medium -> Large). The preview shows exactly how captions will look.
 */
@Composable
fun PlaybackSettings(prefs: PlaybackPrefs, onChange: ((PlaybackPrefs) -> PlaybackPrefs) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Playback", style = MaterialTheme.typography.headlineSmall)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            item { SettingPill("UI sounds", if (prefs.uiSounds) "On" else "Off", prefs.uiSounds) { onChange { it.copy(uiSounds = !it.uiSounds) } } }
            item { SettingPill("Auto-play next", if (prefs.autoplayNext) "On" else "Off", prefs.autoplayNext) { onChange { it.copy(autoplayNext = !it.autoplayNext) } } }
            item { SettingPill("Captions", if (prefs.captionsOn) "On" else "Off", prefs.captionsOn) { onChange { it.copy(captionsOn = !it.captionsOn) } } }
            item { SettingPill("Size", prefs.captionSize.label) { onChange { it.copy(captionSize = it.captionSize.next()) } } }
            item { SettingPill("Text color", prefs.captionColor.label) { onChange { it.copy(captionColor = it.captionColor.next()) } } }
            item { SettingPill("Background", prefs.captionBackground.label) { onChange { it.copy(captionBackground = it.captionBackground.next()) } } }
        }
        CaptionPreview(prefs)
        Text(
            "Auto-play counts down 5 seconds, then starts the next classic. Captions apply to classics that play in this app.",
            style = MaterialTheme.typography.bodySmall,
            color = Hub.TextFaint,
        )
    }
}

private inline fun <reified T : Enum<T>> T.next(): T {
    val all = enumValues<T>()
    return all[(ordinal + 1) % all.size]
}

@Composable
private fun SettingPill(label: String, value: String, on: Boolean = false, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(50)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Hub.SurfaceHigh,
            contentColor = Hub.Text,
            focusedContainerColor = Hub.Text,
            focusedContentColor = Hub.Ink,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.06f),
    ) {
        Row(Modifier.padding(horizontal = 20.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("$label  ", style = MaterialTheme.typography.titleSmall)
            Text(value, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold), color = if (on) Hub.Mint else Color.Unspecified)
        }
    }
}

/** A movie-still-like panel with a sample caption drawn in the chosen style. */
@Composable
private fun CaptionPreview(prefs: PlaybackPrefs) {
    Box(
        Modifier
            .width(560.dp)
            .height(120.dp)
            .background(Brush.linearGradient(listOf(Color(0xFF3A3F55), Color(0xFF1B1E2A), Color(0xFF4B3B2F))), RoundedCornerShape(16.dp)),
        contentAlignment = Alignment.BottomCenter,
    ) {
        if (!prefs.captionsOn) {
            Text("Captions are off", style = MaterialTheme.typography.titleSmall, color = Hub.TextDim, modifier = Modifier.align(Alignment.Center))
        } else {
            val outline = prefs.captionBackground == CaptionBackground.None
            Text(
                "Here's looking at you, kid.",
                style = TextStyle(
                    fontFamily = Manrope,
                    fontWeight = FontWeight.Bold,
                    fontSize = (20 * prefs.captionSize.scale).sp,
                    color = Color(prefs.captionColor.argb),
                    shadow = if (outline) Shadow(Color.Black, blurRadius = 6f) else null,
                ),
                modifier = Modifier
                    .padding(bottom = 14.dp)
                    .background(Color(prefs.captionBackground.argb), RoundedCornerShape(4.dp))
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
    }
}
