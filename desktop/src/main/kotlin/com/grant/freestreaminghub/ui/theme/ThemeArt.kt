package com.grant.freestreaminghub.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import org.jetbrains.skia.Font
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.FontStyle
import org.jetbrains.skia.Paint
import org.jetbrains.skia.TextLine

/**
 * The desktop side of the team backdrops: text drawn with Skia, the desktop's graphics
 * library. Backdrops.kt is shared.
 */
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
