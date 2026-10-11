package com.grant.freestreaminghub.ui.theme

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import com.grant.freestreaminghub.data.ThemeId

/**
 * One theme's colors. The names are roles, so every screen recolors without changes.
 *
 * The rule (redesign 2026-10-11): each theme has ONE accent. [violet] is that accent; [mint]
 * (selected, leans) and [gold] (followed-team stars, score flashes) are the same color, kept as
 * names so screens read clearly. [red] means live and nothing else. [cyan] is only a second
 * data color for charts (the other team's bar); never decoration.
 */
data class Palette(
    val ink: Color,          // App background
    val surface: Color,      // Cards
    val surfaceHigh: Color,  // Unfocused buttons, chips, neutral tags
    val line: Color,         // Hairlines and outlines
    val text: Color,
    val textDim: Color,
    val textFaint: Color,
    val violet: Color,       // The accent
    val cyan: Color,         // Second data color (charts only)
    val mint: Color,         // = accent: selected, leans
    val gold: Color,         // = accent: followed-team stars, score flashes
    val red: Color,          // Live
)

private fun palette(ink: Long, surface: Long, surfaceHigh: Long, line: Long, text: Long, textDim: Long, textFaint: Long, accent: Long, data2: Long, live: Long) =
    Palette(
        ink = Color(ink), surface = Color(surface), surfaceHigh = Color(surfaceHigh), line = Color(line),
        text = Color(text), textDim = Color(textDim), textFaint = Color(textFaint),
        violet = Color(accent), cyan = Color(data2), mint = Color(accent), gold = Color(accent), red = Color(live),
    )

/**
 * Default, "night game": cool charcoal like a stadium after dark, and one accent, the warm amber
 * of scoreboard bulbs. (Replaces the old violet-to-cyan gradient look.)
 */
val DefaultPalette = palette(
    ink = 0xFF0C0F14, surface = 0xFF151920, surfaceHigh = 0xFF20252E, line = 0xFF2B313B,
    text = 0xFFF2F4F7, textDim = 0xFFA9B0BC, textFaint = 0xFF7D8595,
    accent = 0xFFEFB24E, data2 = 0xFF7FA6D6, live = 0xFFEF4B3F,
)

/** Stardew Valley (inspired): dark wood and soil, parchment text, one leafy green accent. */
val StardewPalette = palette(
    ink = 0xFF1A120B, surface = 0xFF2B1D12, surfaceHigh = 0xFF3B2A1A, line = 0xFF4F3824,
    text = 0xFFFFF1D6, textDim = 0xFFDCC7A5, textFaint = 0xFFAA9474,
    accent = 0xFF9BC85E, data2 = 0xFFE0A84A, live = 0xFFE5573B,
)

/** Star Wars (inspired): deep space, one hologram-blue accent, saber red for live. */
val StarWarsPalette = palette(
    ink = 0xFF04050A, surface = 0xFF0D1019, surfaceHigh = 0xFF181C29, line = 0xFF282D3F,
    text = 0xFFF2F4FA, textDim = 0xFFB0B7CA, textFaint = 0xFF7A8197,
    accent = 0xFF7CC6F0, data2 = 0xFFE6D36A, live = 0xFFFF4A3D,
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

    /** The theme's accent as a brush (the wordmark dot, the selected-tab underline, progress). */
    val Accent: Brush get() = androidx.compose.ui.graphics.SolidColor(p.violet)

    /** The current theme's font (Manrope, Pixelify Sans, Orbitron). */
    val Font: FontFamily get() = fontFor(theme)

    /** The font for scores, numbers and small text (see [bodyFontFor]). */
    val Body: FontFamily get() = bodyFontFor(theme)

    fun apply(id: ThemeId) {
        theme = id
        p = paletteFor(id)
    }
}
