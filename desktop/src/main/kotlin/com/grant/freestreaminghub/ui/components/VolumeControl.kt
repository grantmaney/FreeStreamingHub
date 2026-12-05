package com.grant.freestreaminghub.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.grant.freestreaminghub.data.DesktopAudio
import com.grant.freestreaminghub.ui.theme.Hub
import kotlinx.coroutines.delay

/**
 * The desktop app's stream volume, in the bottom-right corner while a stream plays: a speaker
 * (click = mute), a slider (click or drag; the mouse wheel over it also works) and a level meter
 * showing the sound coming from the stream you hear. It shows for a few seconds after the mouse
 * moves or the volume changes (M mutes, + and - step it), and stays while muted or pointed at.
 */
@Composable
fun VolumeControl(lastPointerMove: Long, modifier: Modifier = Modifier) {
    if (DesktopAudio.streams <= 0) return
    var hovered by remember { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    // The meter, read at the screen's frame rate.
    var level by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        while (true) {
            withFrameMillis { }
            level = DesktopAudio.meter()
            now = System.currentTimeMillis()
            delay(33)
        }
    }
    val recent = now - maxOf(lastPointerMove, DesktopAudio.changedAt) < 3_000
    AnimatedVisibility(
        visible = recent || hovered || DesktopAudio.muted,
        enter = fadeIn(tween(160)),
        exit = fadeOut(tween(400)),
        modifier = modifier,
    ) {
        Row(
            Modifier
                .clip(RoundedCornerShape(50))
                .background(Color.Black.copy(alpha = 0.72f))
                .onPointerEvent(PointerEventType.Enter) { hovered = true }
                .onPointerEvent(PointerEventType.Exit) { hovered = false }
                .onPointerEvent(PointerEventType.Scroll) { e ->
                    val dy = e.changes.firstOrNull()?.scrollDelta?.y ?: 0f
                    if (dy != 0f) DesktopAudio.step(if (dy < 0) 0.05f else -0.05f)
                    e.changes.forEach { it.consume() }
                }
                // Clicks here never reach the player underneath (which would pause it).
                .pointerInput(Unit) { detectTapGestures { } }
                .padding(start = 8.dp, end = 16.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Speaker(muted = DesktopAudio.muted || DesktopAudio.volume == 0f, Modifier.size(26.dp).pointerInput(Unit) {
                detectTapGestures { DesktopAudio.toggleMute() }
            })
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Slider(DesktopAudio.volume, dim = DesktopAudio.muted, Modifier.width(120.dp).height(14.dp))
                Meter(level, dim = DesktopAudio.muted, Modifier.width(120.dp).height(4.dp))
            }
            Text(
                if (DesktopAudio.muted) "Muted" else "${(DesktopAudio.volume * 100).toInt()}%",
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.8f),
                modifier = Modifier.width(52.dp),
            )
        }
    }
}

/** A speaker, with sound waves, or a cross when muted. */
@Composable
private fun Speaker(muted: Boolean, modifier: Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val body = Path().apply {
            moveTo(w * 0.12f, h * 0.38f)
            lineTo(w * 0.30f, h * 0.38f)
            lineTo(w * 0.52f, h * 0.18f)
            lineTo(w * 0.52f, h * 0.82f)
            lineTo(w * 0.30f, h * 0.62f)
            lineTo(w * 0.12f, h * 0.62f)
            close()
        }
        drawPath(body, Color.White)
        val stroke = Stroke(width = w * 0.07f, cap = StrokeCap.Round)
        if (muted) {
            drawLine(Hub.Red, Offset(w * 0.64f, h * 0.36f), Offset(w * 0.90f, h * 0.64f), stroke.width, StrokeCap.Round)
            drawLine(Hub.Red, Offset(w * 0.90f, h * 0.36f), Offset(w * 0.64f, h * 0.64f), stroke.width, StrokeCap.Round)
        } else {
            for ((i, r) in listOf(0.16f, 0.30f).withIndex()) {
                drawArc(
                    Color.White.copy(alpha = if (i == 0) 1f else 0.7f),
                    startAngle = -50f, sweepAngle = 100f, useCenter = false,
                    topLeft = Offset(w * 0.50f - w * r, h * 0.5f - h * r), size = Size(w * r * 2, h * r * 2), style = stroke,
                )
            }
        }
    }
}

/** The volume track: click or drag anywhere on it. */
@Composable
private fun Slider(value: Float, dim: Boolean, modifier: Modifier) {
    Box(
        modifier
            .pointerInput(Unit) { detectTapGestures { DesktopAudio.changeVolume(it.x / size.width) } }
            .pointerInput(Unit) { detectHorizontalDragGestures { change, _ -> DesktopAudio.changeVolume(change.position.x / size.width) } },
    ) {
        Canvas(Modifier.fillMaxWidth().fillMaxHeight()) {
            val y = size.height / 2
            val track = 4.dp.toPx()
            val fill = if (dim) Color.White.copy(alpha = 0.35f) else Hub.Violet
            drawRoundRect(Color.White.copy(alpha = 0.2f), Offset(0f, y - track / 2), Size(size.width, track), CornerRadius(track / 2))
            drawRoundRect(fill, Offset(0f, y - track / 2), Size(size.width * value, track), CornerRadius(track / 2))
            drawCircle(if (dim) Color.White.copy(alpha = 0.6f) else Color.White, radius = 6.dp.toPx(), center = Offset(size.width * value, y))
        }
    }
}

/** The stream's sound level: green, then amber, red near the top. Grey while muted (the stream still has sound). */
@Composable
private fun Meter(level: Float, dim: Boolean, modifier: Modifier) {
    Canvas(modifier.clip(RoundedCornerShape(2.dp))) {
        drawRect(Color.White.copy(alpha = 0.12f))
        val brush = if (dim) Brush.horizontalGradient(listOf(Color.White.copy(alpha = 0.4f), Color.White.copy(alpha = 0.4f)))
        else Brush.horizontalGradient(0f to Color(0xFF3FB950), 0.7f to Color(0xFF3FB950), 0.85f to Color(0xFFE3B341), 1f to Color(0xFFE5534B), startX = 0f, endX = size.width)
        drawRect(brush, size = Size(size.width * level.coerceIn(0f, 1f), size.height))
    }
}
