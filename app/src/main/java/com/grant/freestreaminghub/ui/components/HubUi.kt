package com.grant.freestreaminghub.ui.components

import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.grant.freestreaminghub.ui.theme.Hub
import com.grant.freestreaminghub.ui.theme.themeCardDecor

/** Full-screen background: the current theme's backdrop (see ThemeBackdrop) behind the content. */
@Composable
fun HubBackground(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    Box(modifier = modifier.fillMaxSize().background(Hub.Ink)) {
        com.grant.freestreaminghub.ui.theme.ThemeBackdrop(Hub.theme, team = Hub.team)
        content()
    }
}

/** The "hub" wordmark: bold, with a dot in the theme's accent. */
@Composable
fun Wordmark(modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.Bottom) {
        Text("hub", style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.ExtraBold, letterSpacing = (-1).sp), color = Hub.BarText)
        Box(Modifier.padding(start = 3.dp, bottom = 9.dp).width(9.dp).height(9.dp).background(Hub.Violet, CircleShape))
    }
}

/**
 * A text-only nav item for the top bar. Focus shows a soft pill and a gradient underline,
 * so the bar stays quiet until you're on it.
 */
@Composable
fun NavItem(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, selected: Boolean = false, badge: String? = null) {
    var focused by remember { mutableStateOf(false) }
    Surface(
        onClick = { SoundFx.select(); onClick() },
        modifier = modifier.onFocusChanged {
            focused = it.isFocused
            if (it.isFocused) SoundFx.move()
        },
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(50)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color.Transparent,
            // Stardew's bar is dark wood: a parchment pill with brown text when focused.
            focusedContainerColor = if (Hub.IsLight) Hub.Surface else Hub.Text,
            contentColor = if (selected) Hub.BarText else Hub.BarTextDim,
            focusedContentColor = if (Hub.IsLight) Hub.Text else Hub.Ink,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(label, style = MaterialTheme.typography.titleMedium.copy(fontFamily = Hub.Font))
                // A small red count, e.g. live games on the Sports tab.
                badge?.let {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        it,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                        modifier = Modifier.background(Hub.Red, RoundedCornerShape(50)).padding(horizontal = 6.dp, vertical = 1.dp),
                    )
                }
            }
            Box(
                Modifier.padding(top = 3.dp).width(18.dp).height(3.dp)
                    .background(if (selected && !focused) Hub.Accent else SolidColor(Color.Transparent), CircleShape),
            )
        }
    }
}

/** Primary action ("Play"): white pill, grows a little when focused. */
@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Button(
        onClick = { SoundFx.select(); onClick() },
        modifier = modifier.onFocusChanged { if (it.isFocused) SoundFx.move() },
        shape = ButtonDefaults.shape(RoundedCornerShape(if (Hub.theme == com.grant.freestreaminghub.data.ThemeId.Stardew) 8.dp else 50.dp)),
        colors = ButtonDefaults.colors(
            // Unfocused: a slightly brighter glass than secondary buttons, so it still reads as
            // the main action. Only the focused button turns white.
            containerColor = if (Hub.IsLight) Hub.Surface else Hub.Text.copy(alpha = 0.22f),
            contentColor = Hub.Text,
            focusedContainerColor = Hub.Text,
            focusedContentColor = Hub.Ink,
        ),
        // Stardew: parchment buttons in a wooden frame, like the game's menu buttons.
        border = if (Hub.theme == com.grant.freestreaminghub.data.ThemeId.Stardew) {
            ButtonDefaults.border(
                border = androidx.tv.material3.Border(androidx.compose.foundation.BorderStroke(3.dp, Color(0xFF853605)), shape = RoundedCornerShape(8.dp)),
                focusedBorder = androidx.tv.material3.Border(androidx.compose.foundation.BorderStroke(3.dp, Color.White), shape = RoundedCornerShape(8.dp)),
            )
        } else ButtonDefaults.border(),
        scale = ButtonDefaults.scale(focusedScale = 1.06f),
        contentPadding = PaddingValues(horizontal = 28.dp, vertical = 12.dp),
    ) { Text(text, style = MaterialTheme.typography.titleMedium, maxLines = 1, softWrap = false) }
}

/** Secondary action: dark glass pill that turns white when focused. */
@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Button(
        onClick = { SoundFx.select(); onClick() },
        modifier = modifier.onFocusChanged { if (it.isFocused) SoundFx.move() },
        shape = ButtonDefaults.shape(RoundedCornerShape(if (Hub.theme == com.grant.freestreaminghub.data.ThemeId.Stardew) 8.dp else 50.dp)),
        colors = ButtonDefaults.colors(
            containerColor = if (Hub.IsLight) Hub.Surface else Hub.Text.copy(alpha = 0.12f),
            contentColor = Hub.Text,
            focusedContainerColor = Hub.Text,
            focusedContentColor = Hub.Ink,
        ),
        // Stardew: parchment buttons in a wooden frame, like the game's menu buttons.
        border = if (Hub.theme == com.grant.freestreaminghub.data.ThemeId.Stardew) {
            ButtonDefaults.border(
                border = androidx.tv.material3.Border(androidx.compose.foundation.BorderStroke(3.dp, Color(0xFF853605)), shape = RoundedCornerShape(8.dp)),
                focusedBorder = androidx.tv.material3.Border(androidx.compose.foundation.BorderStroke(3.dp, Color.White), shape = RoundedCornerShape(8.dp)),
            )
        } else ButtonDefaults.border(),
        scale = ButtonDefaults.scale(focusedScale = 1.06f),
        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp),
    ) { Text(text, style = MaterialTheme.typography.titleMedium, maxLines = 1, softWrap = false) }
}

/** Row/section heading. */
@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, subtitle: String? = null) {
    Column(modifier) {
        if (Hub.theme == com.grant.freestreaminghub.data.ThemeId.Stardew) {
            // Stardew: the title on a small wooden sign, like the game's signposts and menus.
            Box(
                Modifier
                    .background(Hub.Surface)
                    .themeCardDecor()
                    .padding(horizontal = 18.dp, vertical = 8.dp),
            ) { Text(text, style = MaterialTheme.typography.headlineSmall, color = Hub.Text) }
            // On a parchment plate: the farm behind it (trees, sky) is too busy for small text.
            subtitle?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = Hub.Text,
                    modifier = Modifier.padding(top = 6.dp).background(Hub.Surface.copy(alpha = 0.92f)).padding(horizontal = 6.dp, vertical = 1.dp),
                )
            }
        } else {
            Text(text, style = MaterialTheme.typography.headlineSmall, color = Hub.Heading)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Hub.TextFaint) }
        }
    }
}

/** Small status tag on cards ("Final", "7:30 PM", "▶ Stream"). 12sp: readable from the couch. */
@Composable
fun Badge(text: String, modifier: Modifier = Modifier, color: Color = Hub.Gold, textColor: Color = Hub.Ink) {
    Text(
        text,
        style = TextStyle(fontFamily = Hub.Body, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.2.sp),
        color = textColor,
        modifier = modifier.background(color, RoundedCornerShape(6.dp)).padding(horizontal = 7.dp, vertical = 3.dp),
    )
}

/** Thin progress bar with the accent gradient. [fraction] is 0..1 (a small sliver always shows). */
@Composable
fun ProgressBar(fraction: Float, modifier: Modifier = Modifier) {
    Box(modifier.height(5.dp).background(Color.White.copy(alpha = 0.25f), CircleShape)) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(fraction.coerceIn(0.04f, 1f)).background(Hub.Accent, CircleShape))
    }
}

/** A placeholder block with a soft light sweeping across it, shown while content loads. */
@Composable
fun Shimmer(modifier: Modifier, shape: androidx.compose.ui.graphics.Shape) {
    val t = androidx.compose.animation.core.rememberInfiniteTransition(label = "shimmer")
    val x by t.animateFloat(
        initialValue = -600f,
        targetValue = 1600f,
        animationSpec = androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(1400)),
        label = "x",
    )
    Box(
        modifier.background(
            Brush.linearGradient(
                listOf(Hub.Surface, Hub.SurfaceHigh, Hub.Surface),
                start = androidx.compose.ui.geometry.Offset(x, 0f),
                end = androidx.compose.ui.geometry.Offset(x + 500f, 300f),
            ),
            shape,
        ),
    )
}
