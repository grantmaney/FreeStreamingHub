package androidx.activity.compose

import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi

/**
 * The desktop app's stand-in for Android's BackHandler (androidx.activity is Android-only), so
 * the shared screens compile unchanged. It hands over to Compose Multiplatform's own back
 * handling, which runs on Esc (and on the mouse's back button, see Main.kt).
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun BackHandler(enabled: Boolean = true, onBack: () -> Unit) {
    androidx.compose.ui.backhandler.BackHandler(enabled, onBack)
}
