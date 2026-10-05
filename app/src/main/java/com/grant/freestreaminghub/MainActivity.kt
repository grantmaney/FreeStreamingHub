package com.grant.freestreaminghub

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text

class MainActivity : ComponentActivity() {
    @OptIn(ExperimentalTvMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                TokenCheckScreen()
            }
        }
    }
}

/**
 * Temporary screen for Phase 2, Step 1.
 * Shows only safe facts about the token (whether it's present, its length,
 * and whether it's shaped like a JWT). Never the token itself.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun TokenCheckScreen() {
    val token = BuildConfig.TMDB_READ_TOKEN
    val loaded = token.isNotBlank()
    val looksLikeJwt = token.startsWith("eyJ") && token.split(".").size == 3

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .padding(48.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text("Free Streaming Hub: token check", color = Color.White, fontSize = 36.sp)
        Text("TMDB token loaded: $loaded", color = Color.White, fontSize = 28.sp)
        Text("Length: ${token.length}", color = Color.White, fontSize = 28.sp)
        Text("Looks like a JWT: $looksLikeJwt", color = Color.White, fontSize = 28.sp)
    }
}