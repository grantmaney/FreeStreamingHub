package com.grant.freestreaminghub.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Button
import androidx.tv.material3.Text

/**
 * A friendly error with a Retry button. The button takes focus right away,
 * so pressing OK on the remote retries without any navigating.
 */
@Composable
fun ErrorMessage(
    message: String,
    details: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val retryFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { retryFocus.requestFocus() }

    Column(
        modifier = modifier.padding(48.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(message, color = Color.White, fontSize = 24.sp)
        // The technical reason, small and dim, to help with debugging. Never includes request headers.
        Text(details, color = Color.Gray, fontSize = 14.sp)
        Button(onClick = onRetry, modifier = Modifier.focusRequester(retryFocus)) {
            Text("Retry", fontSize = 18.sp)
        }
    }
}
