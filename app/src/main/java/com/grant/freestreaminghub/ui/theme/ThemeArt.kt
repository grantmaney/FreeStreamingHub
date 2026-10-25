package com.grant.freestreaminghub.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.imageResource
import com.grant.freestreaminghub.R

/**
 * The Android side of the theme backdrops: loading their pictures and drawing text on a Canvas.
 * The desktop app has its own copy of this file (desktop/), so Backdrops.kt is shared as is.
 */
enum class ThemeArt { Stardew, StardewClouds, StarWars }

private val cache = mutableMapOf<ThemeArt, ImageBitmap>()

/** A decoded background picture, kept for the app's lifetime so a theme switch never decodes it again. */
@Composable
fun themeArt(art: ThemeArt): ImageBitmap {
    cache[art]?.let { return it }
    val id = when (art) {
        ThemeArt.Stardew -> R.drawable.bg_stardew
        ThemeArt.StardewClouds -> R.drawable.bg_stardew_clouds
        ThemeArt.StarWars -> R.drawable.bg_starwars
    }
    return ImageBitmap.imageResource(id).also { cache[art] = it }
}

/** Bold text centered on [x] with its baseline at [y], turned [rotate] degrees around (x, [pivotY]). */
fun DrawScope.drawCenteredText(text: String, x: Float, y: Float, size: Float, color: Color, rotate: Float = 0f, pivotY: Float = y) {
    drawIntoCanvas { c ->
        val paint = android.graphics.Paint().apply {
            isAntiAlias = true
            textSize = size
            this.color = color.toArgb()
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            textAlign = android.graphics.Paint.Align.CENTER
        }
        c.nativeCanvas.save()
        if (rotate != 0f) c.nativeCanvas.rotate(rotate, x, pivotY)
        c.nativeCanvas.drawText(text, x, y, paint)
        c.nativeCanvas.restore()
    }
}
