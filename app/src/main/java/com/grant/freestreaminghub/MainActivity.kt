package com.grant.freestreaminghub

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.grant.freestreaminghub.ui.AppNavigation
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
        setContent {
            // Always dark: every screen has a black background, and TV apps are viewed in dim rooms.
            FreeStreamingHubTheme {
                AppNavigation()
            }
        }
    }
}
