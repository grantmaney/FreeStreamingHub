package com.grant.freestreaminghub.ui.theme

import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font

// The desktop app's theme fonts: the same .ttf files as the TV app (app/src/main/res/font),
// loaded as resources. Type.kt is shared.

@OptIn(ExperimentalTextApi::class)
private fun variable(file: String, weight: FontWeight, axis: Int = weight.weight) =
    Font("font/$file", weight, FontStyle.Normal, FontVariation.Settings(FontVariation.weight(axis)))

/** Manrope (SIL Open Font License): a variable font, one file holds every weight. */
val Manrope = FontFamily(
    variable("manrope.ttf", FontWeight.Normal),
    variable("manrope.ttf", FontWeight.Medium),
    variable("manrope.ttf", FontWeight.SemiBold),
    variable("manrope.ttf", FontWeight.Bold),
    variable("manrope.ttf", FontWeight.ExtraBold),
)

/** Pixelify Sans (SIL OFL), for Stardew Valley. */
val PixelifySans = FontFamily(
    variable("pixelify_sans.ttf", FontWeight.Normal, 400),
    variable("pixelify_sans.ttf", FontWeight.Bold, 700),
)

/** Orbitron (SIL OFL), for Star Wars. */
val Orbitron = FontFamily(variable("orbitron.ttf", FontWeight.Medium), variable("orbitron.ttf", FontWeight.Bold))

// League display fonts for team themes (all SIL OFL; licenses/ has each).
val Anton = FontFamily(Font("font/anton.ttf"))
val Graduate = FontFamily(Font("font/graduate.ttf"))
val BebasNeue = FontFamily(Font("font/bebas_neue.ttf"))
val AlfaSlab = FontFamily(Font("font/alfa_slab_one.ttf"))
val BarlowCondensed = FontFamily(Font("font/barlow_condensed_semibold.ttf"))
val Teko = FontFamily(variable("teko.ttf", FontWeight.SemiBold, 600))
