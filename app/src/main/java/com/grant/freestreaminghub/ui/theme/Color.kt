package com.grant.freestreaminghub.ui.theme

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontFamily
import com.grant.freestreaminghub.data.TeamThemeSpec
import com.grant.freestreaminghub.data.ThemeId
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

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
    /** Section titles. Usually [text]; Star Wars uses crawl yellow. */
    val heading: Color = text,
    /** A light theme (Stardew's parchment): dark text on light surfaces. */
    val light: Boolean = false,
    /** Top bar text (Stardew's bar is dark wood, so its text is cream). */
    val barText: Color = text,
    val barTextDim: Color = textDim,
)

/**
 * The colors were checked for contrast (WCAG): text on cards is at least 4.5:1 for even the
 * faintest small labels, and white on the live red is 4.6:1 or more. The design canvas
 * "Hub Sports redesign" (Claude Design) has each palette with its numbers.
 */
private fun palette(
    ink: Long, surface: Long, surfaceHigh: Long, line: Long, text: Long, textDim: Long, textFaint: Long,
    accent: Long, data2: Long, live: Long, heading: Long = text, light: Boolean = false,
    /** The accent when it's text or a small mark (stars, leans); [accent] is for fills. */
    accentText: Long = accent, barText: Long = text, barTextDim: Long = textDim,
) = Palette(
    ink = Color(ink), surface = Color(surface), surfaceHigh = Color(surfaceHigh), line = Color(line),
    text = Color(text), textDim = Color(textDim), textFaint = Color(textFaint),
    violet = Color(accent), cyan = Color(data2), mint = Color(accentText), gold = Color(accentText), red = Color(live),
    heading = Color(heading), light = light, barText = Color(barText), barTextDim = Color(barTextDim),
)

/** Live red on dark themes: white text on it is 4.7:1. */
private const val LiveRed = 0xFFD63A2F

/**
 * Default, "night game": graphite like a stadium after dark, and one accent, the warm amber of
 * scoreboard bulbs. Red is for live and nothing else.
 */
val DefaultPalette = palette(
    ink = 0xFF0B0E13, surface = 0xFF141821, surfaceHigh = 0xFF1D2230, line = 0xFF2A3140,
    text = 0xFFEEF1F6, textDim = 0xFFA9B1BF, textFaint = 0xFF8A93A3,
    accent = 0xFFF2B33D, data2 = 0xFF6FA8E6, live = LiveRed,
)

/**
 * Stardew Valley (inspired): a bright day on the farm. Light theme, like the game's menus:
 * parchment panels in the menus' wooden frames (colors sampled from the game), dark-brown text,
 * leaf green. The top bar is a dark wooden plank with cream text, so tabs never sit on the sky.
 */
val StardewPalette = palette(
    ink = 0xFF9AD3F2, surface = 0xFFF4D9A3, surfaceHigh = 0xFFE8C384, line = 0xFF8A4F23,
    text = 0xFF3B200C, textDim = 0xFF5E3B1C, textFaint = 0xFF6E4823,
    accent = 0xFF3B8228, data2 = 0xFFC9772F, live = 0xFFB8341F, light = true,
    accentText = 0xFF2F6B1F, barText = 0xFFFFF1D6, barTextDim = 0xFFF4D9A3,
)

/**
 * Star Wars (inspired): black space with no colored haze, the opening crawl's yellow for titles,
 * one hologram-blue accent, red for live.
 */
val StarWarsPalette = palette(
    ink = 0xFF030407, surface = 0xFF0B0E16, surfaceHigh = 0xFF151A26, line = 0xFF26324A,
    text = 0xFFEEF2FA, textDim = 0xFFAEB6C8, textFaint = 0xFF8790A6,
    accent = 0xFF72C7F2, data2 = 0xFFFFE81F, live = LiveRed, heading = 0xFFFFE81F,
)

/**
 * A team theme's colors, made from the team's two colors: a dark base tinted with the main
 * color, and the more visible of the two as the accent (brightened if needed so it always
 * reads on the dark base). Live stays red.
 */
fun teamPalette(primary: Long, alt: Long): Palette {
    fun hsl(c: Long) = colorToHsl(c.toInt())
    fun color(h: Float, s: Float, l: Float) = Color(hslToColor(h, s.coerceIn(0f, 1f), l.coerceIn(0f, 1f)))
    val p = hsl(primary)
    // Greys (black, white, silver) carry no hue; tint the base with the other color then.
    val base = if (p[1] < 0.12f || p[2] < 0.06f || p[2] > 0.94f) hsl(alt).takeIf { it[1] >= 0.12f } ?: p else p
    val h = base[0]
    val s = minOf(base[1], 0.55f)
    val ink = color(h, s, 0.075f)
    // Accent: the more colorful of the two (a grey only as a last resort), lightened to read on ink.
    // Red-ish accents would look like the red "live" tags, so they rank last when there's another real color.
    fun reddish(c: FloatArray) = c[0] < 22f || c[0] > 335f
    val candidates = listOf(primary, alt).map { hsl(it) }.sortedByDescending {
        (if (it[1] < 0.12f) 0f else it[1] * (1f - kotlin.math.abs(it[2] - 0.5f))) * (if (reddish(it)) 0.3f else 1f)
    }
    val a = candidates.first()
    // A touch less saturated than the jersey color, so it doesn't buzz on the dark base.
    val accent = color(a[0], minOf(a[1], 0.85f), a[2].coerceIn(0.58f, 0.72f))
    val other = candidates.last()
    return Palette(
        ink = ink,
        surface = color(h, s, 0.12f),
        surfaceHigh = color(h, s, 0.18f),
        line = color(h, s, 0.27f),
        text = color(h, 0.18f, 0.96f),
        textDim = color(h, 0.14f, 0.74f),
        textFaint = color(h, 0.10f, 0.57f),
        violet = accent, cyan = color(other[0], other[1], other[2].coerceIn(0.55f, 0.8f)), mint = accent, gold = accent,
        red = Color(LiveRed),
    )
}

fun paletteFor(id: ThemeId, team: TeamThemeSpec? = null) = when (id) {
    ThemeId.Default -> DefaultPalette
    ThemeId.Stardew -> StardewPalette
    ThemeId.StarWars -> StarWarsPalette
    ThemeId.Team -> team?.let { teamPalette(it.color, it.altColor) } ?: DefaultPalette
}

object Hub {
    var theme by mutableStateOf(ThemeId.Default)
        private set
    /** The team when [theme] is a team theme. */
    var team by mutableStateOf<TeamThemeSpec?>(null)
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
    /** Section titles (crawl yellow in Star Wars). */
    val Heading get() = p.heading
    /** True for light themes (Stardew): dark text on light surfaces. */
    val IsLight get() = p.light
    /** Top bar text: cream on Stardew's wooden bar, the normal text colors elsewhere. */
    val BarText get() = p.barText
    val BarTextDim get() = p.barTextDim

    /**
     * A team's color as a small mark on a card (the tick beside its logo): its main color, or
     * its second one when the main one would vanish into the card (navy on a dark card).
     */
    fun teamMark(primary: Long?, alt: Long?): Color {
        val bgLight = colorToHsl(p.surface.toArgb())[2]
        fun visible(c: Long) = kotlin.math.abs(colorToHsl(c.toInt())[2] - bgLight) > 0.22f
        // Neither shows (black and navy on a dark card): a neutral mark instead.
        val pick = listOfNotNull(primary, alt).firstOrNull(::visible) ?: return p.textFaint
        return Color(pick or 0xFF000000)
    }
    /** The focus outline: the text color, except white on Stardew (it shows against the dark wood frame). */
    val Focus: Color get() = if (theme == ThemeId.Stardew) Color.White else p.text

    /** The theme's accent as a brush (the wordmark dot, the selected-tab underline, progress). */
    val Accent: Brush get() = androidx.compose.ui.graphics.SolidColor(p.violet)

    /** The current theme's display font (Manrope, Pixelify Sans, Orbitron, or the team's league font). */
    val Font: FontFamily get() = fontFor(theme, team?.league)

    /** The font for scores, numbers and small text (see [bodyFontFor]). */
    val Body: FontFamily get() = bodyFontFor(theme)

    /** Card corners: soft by default, small and blocky for pixel art, sharp for Star Wars' HUD. */
    val CardRadius: Dp get() = when (theme) {
        ThemeId.Stardew -> 6.dp
        ThemeId.StarWars -> 4.dp
        ThemeId.Team -> 10.dp
        ThemeId.Default -> 16.dp
    }

    fun apply(id: ThemeId, teamSpec: TeamThemeSpec? = null) {
        theme = id
        team = if (id == ThemeId.Team) teamSpec else null
        p = paletteFor(id, team)
    }
}

/** [hue 0-360, saturation 0-1, lightness 0-1] of an ARGB color (same math as androidx.core's ColorUtils). */
internal fun colorToHsl(argb: Int): FloatArray {
    val r = ((argb shr 16) and 0xFF) / 255f
    val g = ((argb shr 8) and 0xFF) / 255f
    val b = (argb and 0xFF) / 255f
    val max = maxOf(r, g, b)
    val min = minOf(r, g, b)
    val delta = max - min
    val l = (max + min) / 2f
    if (max == min) return floatArrayOf(0f, 0f, l)
    val h = when (max) {
        r -> ((g - b) / delta) % 6f
        g -> (b - r) / delta + 2f
        else -> (r - g) / delta + 4f
    }
    val s = delta / (1f - kotlin.math.abs(2f * l - 1f))
    return floatArrayOf(((h * 60f) % 360f + 360f) % 360f, s.coerceIn(0f, 1f), l.coerceIn(0f, 1f))
}

/** An opaque ARGB color from hue (0-360), saturation and lightness (0-1). */
internal fun hslToColor(h: Float, s: Float, l: Float): Int {
    val c = (1f - kotlin.math.abs(2 * l - 1f)) * s
    val m = l - 0.5f * c
    val x = c * (1f - kotlin.math.abs((h / 60f % 2f) - 1f))
    val (r, g, b) = when ((h.toInt() / 60).coerceIn(0, 5)) {
        0 -> Triple(c, x, 0f)
        1 -> Triple(x, c, 0f)
        2 -> Triple(0f, c, x)
        3 -> Triple(0f, x, c)
        4 -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    fun ch(v: Float) = ((v + m) * 255f).let { kotlin.math.round(it).toInt() }.coerceIn(0, 255)
    return (0xFF shl 24) or (ch(r) shl 16) or (ch(g) shl 8) or ch(b)
}
