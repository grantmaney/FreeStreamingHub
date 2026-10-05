package com.grant.freestreaminghub

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.grant.freestreaminghub.ui.AppNavigation
import com.grant.freestreaminghub.ui.theme.FreeStreamingHubTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            // Always dark: every screen has a black background, and TV apps are viewed in dim rooms.
            FreeStreamingHubTheme(isInDarkTheme = true) {
                AppNavigation()
            }
        }
    }
}
