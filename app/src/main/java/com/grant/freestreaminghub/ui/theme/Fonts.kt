package com.grant.freestreaminghub.ui.theme

import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import com.grant.freestreaminghub.R

// The theme fonts, loaded from res/font. The desktop app has its own copy of this file
// (desktop/) that loads the same .ttf files as resources; Type.kt is shared.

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

/**
 * Pixelify Sans (SIL OFL), for Stardew Valley. Pixel fonts have no real weight range, so only
 * two instances are made (each instance of a variable font costs load time on the TV).
 */
@OptIn(ExperimentalTextApi::class)
private fun pixelify(weight: FontWeight) =
    Font(R.font.pixelify_sans, weight, variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight.coerceIn(400, 700))))

val PixelifySans = FontFamily(pixelify(FontWeight.Normal), pixelify(FontWeight.Bold))

/** Orbitron (SIL OFL): a geometric sci-fi face, for Star Wars. Two weights. */
@OptIn(ExperimentalTextApi::class)
private fun orbitron(weight: FontWeight) =
    Font(R.font.orbitron, weight, variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)))

val Orbitron = FontFamily(orbitron(FontWeight.Medium), orbitron(FontWeight.Bold))

// League display fonts for team themes (all SIL OFL, from Google Fonts; licenses/ has each).
/** NFL: Anton, heavy condensed, like jersey numbers and broadcast graphics. */
val Anton = FontFamily(Font(R.font.anton))
/** College football: Graduate, a varsity-letter block face. */
val Graduate = FontFamily(Font(R.font.graduate))
/** NBA and WNBA: Bebas Neue, the tall condensed caps of arena boards. */
val BebasNeue = FontFamily(Font(R.font.bebas_neue))
/** MLB: Alfa Slab One, a heavy slab like old ballpark lettering. */
val AlfaSlab = FontFamily(Font(R.font.alfa_slab_one))
/** Soccer: Barlow Condensed SemiBold, the clean condensed type of football kits and scoreboards. */
val BarlowCondensed = FontFamily(Font(R.font.barlow_condensed_semibold))
/** NHL: Teko SemiBold, squared-off condensed like hockey numbers. */
@OptIn(ExperimentalTextApi::class)
val Teko = FontFamily(Font(R.font.teko, FontWeight.SemiBold, variationSettings = FontVariation.Settings(FontVariation.weight(600))))
