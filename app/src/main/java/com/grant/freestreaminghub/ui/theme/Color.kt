package com.grant.freestreaminghub.ui.theme

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import com.grant.freestreaminghub.data.ThemeId

/** One theme's colors. The names are roles, so every screen recolors without changes. */
data class Palette(
    val ink: Color,          // App background
    val surface: Color,      // Cards, dialogs
    val surfaceHigh: Color,  // Unfocused buttons and chips
    val line: Color,         // Hairlines and outlines
    val text: Color,
    val textDim: Color,
    val textFaint: Color,
    val violet: Color,       // Accent 1: glows, the wordmark, highlights
    val cyan: Color,         // Accent 2: start times, links
    val mint: Color,         // "Yes" / selected / leans
    val gold: Color,         // Badges, stars, warnings
    val red: Color,          // Live
)

val DefaultPalette = Palette(
    ink = Color(0xFF07080D), surface = Color(0xFF12141C), surfaceHigh = Color(0xFF1C1F2B), line = Color(0xFF2A2E3D),
    text = Color(0xFFF4F5F8), textDim = Color(0xFFA3A8B8), textFaint = Color(0xFF6B7083),
    violet = Color(0xFF8B5CF6), cyan = Color(0xFF22D3EE), mint = Color(0xFF34D399), gold = Color(0xFFFBBF24), red = Color(0xFFF43F5E),
)

/** Stardew Valley (inspired): dark wood and soil, parchment text, leafy green and harvest gold. */
val StardewPalette = Palette(
    ink = Color(0xFF1A120B), surface = Color(0xFF2B1D12), surfaceHigh = Color(0xFF3B2A1A), line = Color(0xFF4F3824),
    text = Color(0xFFFFF1D6), textDim = Color(0xFFD9C3A0), textFaint = Color(0xFFA08A6A),
    violet = Color(0xFF8BC34A), cyan = Color(0xFFF2B33D), mint = Color(0xFF9CCC65), gold = Color(0xFFFFD54F), red = Color(0xFFE5573B),
)

/** Star Wars (inspired): deep space, crawl-text gold, hologram blue, saber red. */
val StarWarsPalette = Palette(
    ink = Color(0xFF000004), surface = Color(0xFF0B0D16), surfaceHigh = Color(0xFF161A28), line = Color(0xFF262B3D),
    text = Color(0xFFF2F4FA), textDim = Color(0xFFAEB5C8), textFaint = Color(0xFF6C7389),
    violet = Color(0xFFFFE81F), cyan = Color(0xFF4FC3F7), mint = Color(0xFF5CE1E6), gold = Color(0xFFFFE81F), red = Color(0xFFFF3B30),
)

fun paletteFor(id: ThemeId) = when (id) {
    ThemeId.Default -> DefaultPalette
    ThemeId.Stardew -> StardewPalette
    ThemeId.StarWars -> StarWarsPalette
}

/**
 * The app's colors and font for the current theme. Each value is Compose state, so switching
 * themes (Settings → Theme) recolors every screen at once, including drawn backgrounds.
 */
object Hub {
    var theme by mutableStateOf(ThemeId.Default)
        private set
    private var p by mutableStateOf(DefaultPalette)

    val Ink get() = p.ink
    val Surface get() = p.surface
    val SurfaceHigh get() = p.surfaceHigh
    val Line get() = p.line
    val Text get() = p.text
    val TextDim get() = p.textDim
    val TextFaint get() = p.textFaint
    val Violet get() = p.violet
    val Cyan get() = p.cyan
    val Mint get() = p.mint
    val Gold get() = p.gold
    val Red get() = p.red

    /** The signature accent, used for the wordmark, progress, and highlights. */
    val Accent: Brush get() = Brush.horizontalGradient(listOf(p.violet, p.cyan))

    /** The current theme's font (Manrope, Pixelify Sans, Orbitron). */
    val Font: FontFamily get() = fontFor(theme)

    /** The font for scores, numbers and small text (see [bodyFontFor]). */
    val Body: FontFamily get() = bodyFontFor(theme)

    fun apply(id: ThemeId) {
        theme = id
        p = paletteFor(id)
    }
}
