package com.grant.freestreaminghub.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.text.TextStyle
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.LocalTextStyle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.darkColorScheme

/**
 * The app's look. Always dark (TVs are watched in dim rooms), Hub colors, Manrope everywhere.
 * Plain Text() calls pick up Manrope through LocalTextStyle.
 */
@Composable
fun FreeStreamingHubTheme(content: @Composable () -> Unit) {
    val colors = darkColorScheme(
        primary = Hub.Text,
        onPrimary = Hub.Ink,
        secondary = Hub.Cyan,
        tertiary = Hub.Violet,
        background = Hub.Ink,
        onBackground = Hub.Text,
        surface = Hub.Surface,
        onSurface = Hub.Text,
        surfaceVariant = Hub.SurfaceHigh,
        onSurfaceVariant = Hub.TextDim,
        border = Hub.Line,
    )
    MaterialTheme(colorScheme = colors, typography = Typography) {
        CompositionLocalProvider(
            LocalTextStyle provides TextStyle(fontFamily = Manrope),
            LocalContentColor provides Hub.Text,
            content = content,
        )
    }
}
