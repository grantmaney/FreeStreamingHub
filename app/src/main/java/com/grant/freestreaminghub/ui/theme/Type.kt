package com.grant.freestreaminghub.ui.theme

import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Typography
import com.grant.freestreaminghub.R
import com.grant.freestreaminghub.data.ThemeId

/**
 * Manrope (SIL Open Font License), bundled in res/font. It's a "variable" font: one file holds
 * every weight, and each Font below picks one.
 */
@OptIn(ExperimentalTextApi::class)
private fun manrope(weight: FontWeight) =
    Font(R.font.manrope, weight, variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)))

val Manrope = FontFamily(
    manrope(FontWeight.Normal),
    manrope(FontWeight.Medium),
    manrope(FontWeight.SemiBold),
    manrope(FontWeight.Bold),
    manrope(FontWeight.ExtraBold),
)

/** Pixelify Sans (SIL OFL): a readable pixel font, for the Stardew Valley theme. Weights 400-700. */
@OptIn(ExperimentalTextApi::class)
private fun pixelify(weight: FontWeight) =
    Font(R.font.pixelify_sans, weight, variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight.coerceIn(400, 700))))

val PixelifySans = FontFamily(listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold, FontWeight.ExtraBold).map(::pixelify))

/** Orbitron (SIL OFL): a sleek geometric sci-fi font, for the Star Wars theme. Weights 400-900. */
@OptIn(ExperimentalTextApi::class)
private fun orbitron(weight: FontWeight) =
    Font(R.font.orbitron, weight, variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)))

val Orbitron = FontFamily(listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold, FontWeight.ExtraBold).map(::orbitron))

fun fontFor(id: ThemeId): FontFamily = when (id) {
    ThemeId.Default -> Manrope
    ThemeId.Stardew -> PixelifySans
    ThemeId.StarWars -> Orbitron
}

/**
 * The font for scores, lines, times and small text: Manrope in every theme. Themed display
 * fonts (pixel, Orbitron) are for headings and the top bar; numbers must read at a glance, and
 * both themed fonts have hard-to-read digits (Pixelify's 5 looks like S, Orbitron's 0 is slashed).
 */
@Suppress("UNUSED_PARAMETER")
fun bodyFontFor(id: ThemeId): FontFamily = Manrope

/** Orbitron runs wide, so its text is set a little smaller to fit the same cards. */
private fun sizeScale(family: FontFamily) = if (family == Orbitron) 0.86f else 1f

/** Every tv-material Text uses these unless a screen overrides them. */
fun typographyFor(id: ThemeId): Typography {
    // Sentences (body styles) stay in Manrope in every theme: themed fonts are for titles and numbers.
    fun style(size: Int, weight: FontWeight, line: Int = (size * 1.3).toInt(), spacing: Double = 0.0, family: FontFamily = fontFor(id)): TextStyle {
        val k = sizeScale(family)
        return TextStyle(fontFamily = family, fontSize = (size * k).sp, fontWeight = weight, lineHeight = (line * k).sp, letterSpacing = spacing.sp)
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
