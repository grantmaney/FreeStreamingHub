package com.grant.freestreaminghub.ui.components

import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.graphics.drawscope.rotate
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

/**
 * The Sports LIVE logo: the mark (four sports balls, like the app icon; scripts/make_logo.py), "Sports" in bold and "LIVE" in a small live-red tag.
 */
@Composable
fun Wordmark(modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        LogoMark(Modifier.size(34.dp))
        Spacer(Modifier.width(10.dp))
        Text(
            "Sports",
            style = MaterialTheme.typography.headlineSmall.copy(fontFamily = Hub.Body, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.5).sp),
            color = Hub.BarText,
        )
        LiveTag(Modifier.padding(start = 7.dp))
    }
}

/** "LIVE" in white on the live red, the logo's tag. */
@Composable
fun LiveTag(modifier: Modifier = Modifier, red: Color = Hub.Red, size: androidx.compose.ui.unit.TextUnit = 15.sp) {
    Text(
        "LIVE",
        style = TextStyle(fontFamily = Hub.Body, fontWeight = FontWeight.ExtraBold, fontSize = size, letterSpacing = 0.5.sp),
        color = Color.White,
        modifier = modifier.background(red, RoundedCornerShape(5.dp)).padding(horizontal = 6.dp, vertical = 1.dp),
    )
}

/**
 * The logo's mark, "Four sports": a football, basketball, hockey puck and baseball on four dark
 * tiles. This is the bold drawing meant for small sizes (scripts/make_logo.py draws the same one
 * for the PC's small icons; the app icon and TV banner use the detailed one).
 */
@Composable
fun LogoMark(modifier: Modifier = Modifier, tile: Color = Color(0xFF1D2230)) {
    Canvas(modifier) {
        val k = size.width / 100f
        fun o(x: Float, y: Float) = Offset(x * k, y * k)
        val corner = androidx.compose.ui.geometry.CornerRadius(6 * k)
        for ((x, y) in listOf(8f to 8f, 52f to 8f, 8f to 52f, 52f to 52f)) {
            drawRoundRect(tile, o(x, y), androidx.compose.ui.geometry.Size(40 * k, 40 * k), corner)
        }
        // Football: brown, pointed tips, one white lace line; tilted 30 degrees.
        rotate(-30f, o(28f, 28f)) {
            val ball = androidx.compose.ui.graphics.Path().apply {
                moveTo(12 * k, 28 * k)
                quadraticTo(28 * k, 12 * k, 44 * k, 28 * k)
                quadraticTo(28 * k, 44 * k, 12 * k, 28 * k)
                close()
            }
            drawPath(ball, Color(0xFF8B4A26))
            drawLine(Color.White, o(21f, 28f), o(35f, 28f), 3 * k, androidx.compose.ui.graphics.StrokeCap.Round)
        }
        // Basketball: orange with a dark cross.
        val seam = Color(0xFF2A1608)
        drawCircle(Color(0xFFE8772E), 15 * k, o(72f, 28f))
        drawLine(seam, o(57f, 28f), o(87f, 28f), 2.6f * k)
        drawLine(seam, o(72f, 13f), o(72f, 43f), 2.6f * k)
        // Hockey puck: black with a grey rim, seen from a little above.
        val rim = Color(0xFF8A93A3)
        val rimStroke = androidx.compose.ui.graphics.drawscope.Stroke(1.5f * k)
        val puckSize = androidx.compose.ui.geometry.Size(30 * k, 11 * k)
        drawOval(Color(0xFF0A0C10), o(13f, 70.5f), puckSize)
        drawOval(rim, o(13f, 70.5f), puckSize, style = rimStroke)
        drawRect(Color(0xFF0A0C10), o(13f, 67f), androidx.compose.ui.geometry.Size(30 * k, 9 * k))
        drawLine(rim, o(13f, 67f), o(13f, 76f), 1.5f * k)
        drawLine(rim, o(43f, 67f), o(43f, 76f), 1.5f * k)
        drawOval(Color(0xFF3A404A), o(13f, 61.5f), puckSize)
        drawOval(rim, o(13f, 61.5f), puckSize, style = rimStroke)
        // Baseball: white with two red seams.
        drawCircle(Color.White, 15 * k, o(72f, 72f))
        val stitch = androidx.compose.ui.graphics.drawscope.Stroke(2.8f * k)
        for (side in listOf(-1f, 1f)) {
            val x = 72f + side * 10.2f
            val curve = androidx.compose.ui.graphics.Path().apply {
                moveTo(x * k, 61.8f * k)
                quadraticTo((x - side * 6.6f) * k, 72 * k, x * k, 82.2f * k)
            }
            drawPath(curve, Color(0xFFD0312D), style = stitch)
        }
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
            focusedContainerColor = Hub.Text,
            contentColor = if (selected) Hub.BarText else Hub.BarTextDim,
            focusedContentColor = Hub.Ink,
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
        shape = ButtonDefaults.shape(RoundedCornerShape(50.dp)),
        colors = ButtonDefaults.colors(
            // Unfocused: a slightly brighter glass than secondary buttons, so it still reads as
            // the main action. Only the focused button turns white.
            containerColor = Hub.Text.copy(alpha = 0.22f),
            contentColor = Hub.Text,
            focusedContainerColor = Hub.Text,
            focusedContentColor = Hub.Ink,
        ),
        scale = ButtonDefaults.scale(focusedScale = 1.06f),
        contentPadding = PaddingValues(horizontal = 28.dp, vertical = 12.dp),
    ) { Text(text, style = MaterialTheme.typography.titleMedium, maxLines = 1, softWrap = false) }
}

/**
 * Secondary action: dark glass pill that turns white when focused. [primary] gives it the main
 * action's brighter glass, so one button can switch roles (Multi-View → Watch) without being
 * swapped for another one, which would drop the focus.
 */
@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, primary: Boolean = false) {
    Button(
        onClick = { SoundFx.select(); onClick() },
        modifier = modifier.onFocusChanged { if (it.isFocused) SoundFx.move() },
        shape = ButtonDefaults.shape(RoundedCornerShape(50.dp)),
        colors = ButtonDefaults.colors(
            containerColor = Hub.Text.copy(alpha = if (primary) 0.22f else 0.12f),
            contentColor = Hub.Text,
            focusedContainerColor = Hub.Text,
            focusedContentColor = Hub.Ink,
        ),
        scale = ButtonDefaults.scale(focusedScale = 1.06f),
        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp),
    ) { Text(text, style = MaterialTheme.typography.titleMedium, maxLines = 1, softWrap = false) }
}

/** Row/section heading. */
@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, subtitle: String? = null) {
    Column(modifier) {
        Text(text, style = MaterialTheme.typography.headlineSmall, color = Hub.Heading)
        subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Hub.TextFaint) }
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
