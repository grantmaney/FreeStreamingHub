package com.grant.freestreaminghub.ui.sports

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.grant.freestreaminghub.data.UpdateInfo
import com.grant.freestreaminghub.data.Updates
import com.grant.freestreaminghub.ui.components.LogoMark
import com.grant.freestreaminghub.ui.components.SecondaryButton
import com.grant.freestreaminghub.ui.theme.Hub

/** One button of a [Prompt]: its label, what it does, and whether it's the main one. */
data class PromptButton(val label: String, val primary: Boolean = false, val onClick: () -> Unit)

/**
 * A card over the whole screen (the rest dimmed) with a title, a few lines and buttons. The focus
 * starts on the first button and can't wander off to the screen underneath; Back = [onBack].
 */
@Composable
fun Prompt(title: String, lines: List<String>, buttons: List<PromptButton>, onBack: (() -> Unit)?, key: Any = title) {
    val first = remember(key) { FocusRequester() }
    BackHandler(enabled = onBack != null) { onBack?.invoke() }
    LaunchedEffect(key, buttons.size) { runCatching { first.requestFocus() } }
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.72f)), contentAlignment = Alignment.Center) {
        Column(
            Modifier
                .width(640.dp)
                .background(Hub.Surface, RoundedCornerShape(24.dp))
                .padding(40.dp)
                .focusProperties { onExit = { cancelFocusChange() } }
                .focusGroup(),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LogoMark(Modifier.size(34.dp))
                Spacer(Modifier.width(14.dp))
                Text(title, style = MaterialTheme.typography.headlineSmall, color = Hub.Text)
            }
            Spacer(Modifier.height(18.dp))
            lines.forEach { Text(it, style = MaterialTheme.typography.bodyLarge, color = Hub.TextDim, modifier = Modifier.padding(bottom = 8.dp)) }
            Spacer(Modifier.height(18.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                buttons.forEachIndexed { i, b ->
                    SecondaryButton(b.label, b.onClick, if (i == 0) Modifier.focusRequester(first) else Modifier, primary = b.primary)
                }
            }
        }
    }
}

/** First start with no teams followed: a short hello and a way straight to picking teams. */
@Composable
fun WelcomePrompt(onPickTeams: () -> Unit, onSkip: () -> Unit) {
    Prompt(
        "Welcome to Sports LIVE",
        listOf(
            "Live scores for every game today, and a ▶ Stream tag on the ones you can watch here. Press OK on one to watch.",
            "Follow your teams and their games come first, with a big card at the top while they play.",
            "Multi-View puts up to 4 games on screen at once.",
        ),
        listOf(PromptButton("Pick my teams", primary = true, onClick = onPickTeams), PromptButton("Not now", onClick = onSkip)),
        onBack = onSkip,
    )
}

/** The update prompt for each step: on offer, downloading, permission, installing, failed. */
@Composable
fun UpdatePrompt(state: Updates.State, onInstall: (UpdateInfo) -> Unit) {
    when (state) {
        is Updates.State.Available -> Prompt(
            "Update ready",
            listOfNotNull(
                "Sports LIVE ${state.info.versionName} is ready to install. It takes about a minute.",
                state.info.notes.takeIf { it.isNotBlank() }?.let { "What's new: $it" },
                "On the next screen Android starts on Cancel: press Left to Update, then OK.",
            ),
            listOf(PromptButton("Update now", primary = true) { onInstall(state.info) }, PromptButton("Later") { Updates.later(state.info) }),
            onBack = { Updates.later(state.info) },
            key = "available",
        )
        is Updates.State.Downloading -> Prompt(
            "Downloading the update",
            listOf("${state.percent}%  ·  Keep this screen open."),
            emptyList(),
            onBack = null,
            key = "downloading",
        )
        is Updates.State.NeedsPermission -> Prompt(
            "One-time setting",
            listOf(
                "To update itself, Sports LIVE needs permission to install apps.",
                "On the screen that opened, press OK to turn on Sports LIVE, then press Back. The update starts by itself.",
            ),
            listOf(PromptButton("Open the setting", primary = true) { com.grant.freestreaminghub.data.AppInstaller.openPermissionSettings() }, PromptButton("Later") { Updates.later(state.info) }),
            onBack = { Updates.later(state.info) },
            key = "permission",
        )
        is Updates.State.Installing -> Prompt(
            "Installing…",
            listOf("On Android's screen, press Left to Update, then OK. Sports LIVE closes; open it again for the new version."),
            listOf(PromptButton("Try again", primary = true) { onInstall(state.info) }, PromptButton("Later") { Updates.later(state.info) }),
            onBack = { Updates.later(state.info) },
            key = "installing",
        )
        is Updates.State.Failed -> Prompt(
            "The update didn't finish",
            listOf(state.message),
            listOf(PromptButton("Try again", primary = true) { onInstall(state.info) }, PromptButton("Later") { Updates.later(state.info) }),
            onBack = { Updates.later(state.info) },
            key = "failed",
        )
        Updates.State.Idle -> Unit
    }
}
