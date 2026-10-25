package com.grant.freestreaminghub.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toComposeImageBitmap
import org.jetbrains.skia.Font
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.FontStyle
import org.jetbrains.skia.Paint
import org.jetbrains.skia.TextLine

/**
 * The desktop side of the theme backdrops: the same pictures as the TV app (loaded as
 * resources) and text drawn with Skia, the desktop's graphics library. Backdrops.kt is shared.
 */
enum class ThemeArt { Stardew, StardewClouds, StarWars }

private val cache = mutableMapOf<ThemeArt, ImageBitmap>()

/** A decoded background picture, kept for the app's lifetime. */
@Composable
fun themeArt(art: ThemeArt): ImageBitmap = cache.getOrPut(art) {
    val file = when (art) {
        ThemeArt.Stardew -> "bg_stardew.png"
        ThemeArt.StardewClouds -> "bg_stardew_clouds.png"
        ThemeArt.StarWars -> "bg_starwars.jpg"
    }
    val bytes = ThemeArt::class.java.getResourceAsStream("/drawable-nodpi/$file")!!.use { it.readBytes() }
    org.jetbrains.skia.Image.makeFromEncoded(bytes).toComposeImageBitmap()
}

private val bold by lazy { FontMgr.default.matchFamilyStyle(null, FontStyle.BOLD) }

/** Bold text centered on [x] with its baseline at [y], turned [rotate] degrees around (x, [pivotY]). */
fun DrawScope.drawCenteredText(text: String, x: Float, y: Float, size: Float, color: Color, rotate: Float = 0f, pivotY: Float = y) {
    drawIntoCanvas { c ->
        val canvas = c.nativeCanvas
        val line = TextLine.make(text, Font(bold, size))
        val paint = Paint().apply { isAntiAlias = true; this.color = color.toArgb() }
        canvas.save()
        if (rotate != 0f) {
            canvas.translate(x, pivotY)
            canvas.rotate(rotate)
            canvas.translate(-x, -pivotY)
        }
        canvas.drawTextLine(line, x - line.width / 2, y, paint)
        canvas.restore()
    }
}
