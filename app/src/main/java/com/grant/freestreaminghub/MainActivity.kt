package com.grant.freestreaminghub

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.grant.freestreaminghub.ui.AppNavigation
import com.grant.freestreaminghub.ui.theme.FreeStreamingHubTheme
import android.view.KeyEvent
import com.grant.freestreaminghub.ui.components.SoundFx
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.grant.freestreaminghub.ui.theme.Hub

class MainActivity : ComponentActivity() {
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            SoundFx.back()
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            // Wait for the saved settings (a few ms) so the first frame already has your theme and
            // display size, instead of flashing the defaults.
            val loaded by HubApp.settings.prefs.collectAsStateWithLifecycle(null)
            val prefs = loaded ?: return@setContent
            // Theme (Settings): colors, background, font and sounds.
            val team = prefs.teamTheme.takeIf { prefs.theme == com.grant.freestreaminghub.data.ThemeId.Team }
            if (Hub.theme != prefs.theme || Hub.team != team) Hub.apply(prefs.theme, team)
            // Load every theme font in the background at start-up, so switching themes never
            // waits on a font file (that wait froze the TV for seconds the first time).
            val fonts = androidx.compose.ui.platform.LocalFontFamilyResolver.current
            androidx.compose.runtime.LaunchedEffect(Unit) {
                com.grant.freestreaminghub.ui.theme.AllThemeFonts.forEach { runCatching { fonts.preload(it) } }
            }
            // Display size (Settings): scale the whole UI by shrinking dp.
            val base = LocalDensity.current
            val scale = prefs.displaySize.scale
            CompositionLocalProvider(LocalDensity provides Density(base.density * scale, base.fontScale)) {
                // Always dark: every screen has a black background, and TV apps are viewed in dim rooms.
                FreeStreamingHubTheme {
                    AppNavigation()
                }
            }
        }
    }
}
