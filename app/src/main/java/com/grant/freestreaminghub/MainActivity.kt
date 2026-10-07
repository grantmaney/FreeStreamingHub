package com.grant.freestreaminghub

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.grant.freestreaminghub.ui.AppNavigation
import com.grant.freestreaminghub.ui.PlayerRoute
import com.grant.freestreaminghub.ui.theme.FreeStreamingHubTheme
import android.view.KeyEvent
import com.grant.freestreaminghub.ui.components.SoundFx

class MainActivity : ComponentActivity() {
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            SoundFx.back()
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Developer Sandbox Mode launch hook (debug builds only; release ignores it):
        // adb shell am start -S -n com.grant.freestreaminghub/.MainActivity --es sandbox_url <url> --es sandbox_title <title>
        // Only on a fresh start, so rotating/recreating the activity doesn't reopen the player.
        val sandboxUrl = intent.getStringExtra("sandbox_url")
        val sandboxStream = if (BuildConfig.DEBUG && savedInstanceState == null && sandboxUrl != null) {
            PlayerRoute(id = "sandbox", startMs = 0, queue = "", streamUrl = sandboxUrl, streamTitle = intent.getStringExtra("sandbox_title"))
        } else {
            null
        }
        setContent {
            // Always dark: every screen has a black background, and TV apps are viewed in dim rooms.
            FreeStreamingHubTheme {
                AppNavigation(sandboxStream)
            }
        }
    }
}
