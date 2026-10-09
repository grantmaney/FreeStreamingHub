package com.grant.freestreaminghub.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.Glow
import com.grant.freestreaminghub.ui.theme.Hub

/** A white arc spinning on a faint ring (loading). */
@Composable
fun Spinner(modifier: Modifier = Modifier) {
    val t = rememberInfiniteTransition(label = "spin")
    val angle by t.animateFloat(0f, 360f, infiniteRepeatable(tween(900, easing = LinearEasing)), label = "angle")
    Canvas(modifier.size(46.dp)) {
        drawArc(Color.White.copy(alpha = 0.15f), 0f, 360f, false, style = Stroke(4.dp.toPx()))
        drawArc(Color.White, angle, 90f, false, style = Stroke(4.dp.toPx(), cap = StrokeCap.Round))
    }
}

/** The violet glow under a focused card. */
@Composable
fun hubCardGlow() = CardDefaults.glow(focusedGlow = Glow(elevationColor = Hub.Violet.copy(alpha = 0.55f), elevation = 20.dp))
