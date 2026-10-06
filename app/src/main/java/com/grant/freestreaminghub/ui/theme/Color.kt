package com.grant.freestreaminghub.ui.theme

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

/** The Hub palette: near-black blue, soft text, and an electric violet-to-cyan accent. */
object Hub {
    val Ink = Color(0xFF07080D)          // App background
    val Surface = Color(0xFF12141C)      // Cards, dialogs
    val SurfaceHigh = Color(0xFF1C1F2B)  // Unfocused buttons and chips
    val Line = Color(0xFF2A2E3D)         // Hairlines and outlines
    val Text = Color(0xFFF4F5F8)
    val TextDim = Color(0xFFA3A8B8)
    val TextFaint = Color(0xFF6B7083)

    val Violet = Color(0xFF8B5CF6)
    val Cyan = Color(0xFF22D3EE)
    val Mint = Color(0xFF34D399)         // "You have this" / selected
    val Gold = Color(0xFFFBBF24)         // Badges, warnings
    val Red = Color(0xFFF43F5E)          // Progress bars

    /** The signature accent, used for the wordmark, progress, and highlights. */
    val Accent = Brush.horizontalGradient(listOf(Violet, Cyan))
}
