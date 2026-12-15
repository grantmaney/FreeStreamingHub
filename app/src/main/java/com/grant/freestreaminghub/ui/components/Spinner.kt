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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.Glow
import com.grant.freestreaminghub.ui.theme.Hub

/** A white arc spinning on a faint ring (loading). */
@Composable
fun Spinner(modifier: Modifier = Modifier, size: Dp = 46.dp, stroke: Dp = 4.dp, color: Color = Color.White) {
    val t = rememberInfiniteTransition(label = "spin")
    val angle by t.animateFloat(0f, 360f, infiniteRepeatable(tween(900, easing = LinearEasing)), label = "angle")
    Canvas(modifier.size(size)) {
        drawArc(color.copy(alpha = 0.15f), 0f, 360f, false, style = Stroke(stroke.toPx()))
        drawArc(color, angle, 90f, false, style = Stroke(stroke.toPx(), cap = StrokeCap.Round))
    }
}

/** Focused cards get no colored glow: the white ring and the lift already say "you're here". */
@Composable
fun hubCardGlow() = CardDefaults.glow(focusedGlow = Glow.None)
