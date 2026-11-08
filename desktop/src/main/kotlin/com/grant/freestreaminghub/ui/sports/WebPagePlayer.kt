package com.grant.freestreaminghub.ui.sports

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.grant.freestreaminghub.ui.components.SecondaryButton
import com.grant.freestreaminghub.ui.theme.Hub
import java.awt.Desktop
import java.net.URI

/**
 * The desktop app's copy: a web-page stream (the second site's game page) opens in the PC's
 * default browser, since the app has no built-in browser here.
 */
@Composable
fun WebPagePlayer(url: String, title: String, onExit: () -> Unit) {
    LaunchedEffect(url) { runCatching { Desktop.getDesktop().browse(URI(url)) } }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("$title opened in your browser.", style = MaterialTheme.typography.titleMedium, color = Hub.Text)
            SecondaryButton("Back", onClick = onExit)
        }
    }
}
