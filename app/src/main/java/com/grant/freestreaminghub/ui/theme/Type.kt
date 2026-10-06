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

private fun style(size: Int, weight: FontWeight, line: Int = (size * 1.3).toInt(), spacing: Double = 0.0) =
    TextStyle(fontFamily = Manrope, fontSize = size.sp, fontWeight = weight, lineHeight = line.sp, letterSpacing = spacing.sp)

/** Every tv-material Text uses these unless a screen overrides them. */
val Typography = Typography(
    displayLarge = style(56, FontWeight.ExtraBold, spacing = -1.0),
    displayMedium = style(44, FontWeight.ExtraBold, spacing = -0.5),
    displaySmall = style(36, FontWeight.Bold),
    headlineLarge = style(32, FontWeight.Bold),
    headlineMedium = style(28, FontWeight.Bold),
    headlineSmall = style(24, FontWeight.SemiBold),
    titleLarge = style(22, FontWeight.SemiBold),
    titleMedium = style(18, FontWeight.SemiBold),
    titleSmall = style(15, FontWeight.SemiBold),
    bodyLarge = style(18, FontWeight.Normal, line = 26),
    bodyMedium = style(16, FontWeight.Normal, line = 23),
    bodySmall = style(14, FontWeight.Normal, line = 20),
    labelLarge = style(16, FontWeight.SemiBold),
    labelMedium = style(13, FontWeight.Bold, spacing = 0.5),
    labelSmall = style(11, FontWeight.Bold, spacing = 0.8),
)
