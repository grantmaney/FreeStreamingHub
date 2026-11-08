package com.grant.freestreaminghub.ui.theme

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontSynthesis
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Typography
import com.grant.freestreaminghub.data.League
import com.grant.freestreaminghub.data.ThemeId

fun leagueFont(league: League): FontFamily = when (league) {
    League.NFL -> Anton
    League.CFB -> Graduate
    League.NBA, League.WNBA -> BebasNeue
    League.CBB -> Graduate
    League.NHL -> Teko
    League.MLB -> AlfaSlab
    League.MLS, League.EPL -> BarlowCondensed
}

fun fontFor(id: ThemeId, league: League? = null): FontFamily = when (id) {
    ThemeId.Default -> Manrope
    ThemeId.Stardew -> PixelifySans
    ThemeId.StarWars -> Orbitron
    ThemeId.Team -> league?.let(::leagueFont) ?: Manrope
}

/** Every font a theme can use, so the app can load them all at start-up (switching is then instant). */
val AllThemeFonts: List<FontFamily> get() = listOf(Manrope, PixelifySans, Orbitron, Anton, Graduate, BebasNeue, AlfaSlab, BarlowCondensed, Teko)

/**
 * The font for scores, lines, times and small text: Manrope in every theme. Themed display
 * fonts are for headings and the top bar; numbers must read at a glance (Pixelify's 5 looks like
 * S, Orbitron's 0 is slashed, condensed league fonts get cramped at small sizes).
 */
@Suppress("UNUSED_PARAMETER")
fun bodyFontFor(id: ThemeId): FontFamily = Manrope

/** Wide faces are set a little smaller and tall condensed ones a little larger, to fit the same space. */
private fun sizeScale(family: FontFamily) = when (family) {
    Orbitron, Graduate, AlfaSlab -> 0.86f
    Anton, BebasNeue, Teko, BarlowCondensed -> 1.12f
    else -> 1f
}

/** Every tv-material Text uses these unless a screen overrides them. */
fun typographyFor(id: ThemeId, league: League? = null): Typography {
    val display = fontFor(id, league)
    // Sentences (body styles) stay in Manrope in every theme: themed fonts are for titles and names.
    fun style(size: Int, weight: FontWeight, line: Int = (size * 1.3).toInt(), spacing: Double = 0.0, family: FontFamily = display): TextStyle {
        val k = sizeScale(family)
        return TextStyle(
            fontFamily = family, fontSize = (size * k).sp, fontWeight = weight, lineHeight = (line * k).sp, letterSpacing = spacing.sp,
            // Single-weight display fonts must not get a fake bold smeared on.
            fontSynthesis = if (family == Manrope) FontSynthesis.All else FontSynthesis.None,
        )
    }
    return Typography(
        displayLarge = style(56, FontWeight.ExtraBold, spacing = -1.0),
        displayMedium = style(44, FontWeight.ExtraBold, spacing = -0.5),
        displaySmall = style(36, FontWeight.Bold),
        headlineLarge = style(32, FontWeight.Bold),
        headlineMedium = style(28, FontWeight.Bold),
        headlineSmall = style(24, FontWeight.SemiBold),
        titleLarge = style(22, FontWeight.SemiBold),
        titleMedium = style(18, FontWeight.SemiBold, family = bodyFontFor(id)),
        titleSmall = style(15, FontWeight.SemiBold, family = bodyFontFor(id)),
        bodyLarge = style(18, FontWeight.Normal, line = 26, family = Manrope),
        bodyMedium = style(16, FontWeight.Normal, line = 23, family = Manrope),
        bodySmall = style(14, FontWeight.Normal, line = 20, family = Manrope),
        labelLarge = style(16, FontWeight.SemiBold, family = bodyFontFor(id)),
        labelMedium = style(13, FontWeight.Bold, spacing = 0.5, family = bodyFontFor(id)),
        labelSmall = style(11, FontWeight.Bold, spacing = 0.8, family = bodyFontFor(id)),
    )
}
