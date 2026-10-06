package com.grant.freestreaminghub.ui.classics

import android.view.KeyEvent
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.grant.freestreaminghub.HubApp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Full-screen in-app player for public-domain films (Media3 ExoPlayer).
 *
 * Remote: OK = show controls / play-pause, Left/Right = back/forward 10 s (hold to keep
 * skipping), Back = hide controls, then leave.
 * The position is saved every 10 s and on exit, so the film can be resumed later.
 */
@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(id: String, title: String, url: String, startMs: Long) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val player = remember {
        ExoPlayer.Builder(context)
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(10_000)
            .build()
            .apply {
                setMediaItem(
                    MediaItem.Builder()
                        .setUri(url)
                        .setMediaMetadata(MediaMetadata.Builder().setTitle(title).build())
                        .build(),
                )
                if (startMs > 0) seekTo(startMs)
                prepare()
                playWhenReady = true
            }
    }

    fun save() {
        val pos = player.currentPosition
        val dur = player.duration.takeIf { it > 0 } ?: 0L
        if (pos > 0) HubApp.appScope.launch { HubApp.library.saveProgress(id, title, pos, dur) }
    }

    // Save progress regularly while playing.
    LaunchedEffect(player) {
        while (true) {
            delay(10_000)
            if (player.isPlaying) save()
        }
    }

    // Pause when the app goes to the background (e.g. Home button); release when leaving.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                player.pause()
                save()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            save()
            player.release()
        }
    }

    AndroidView(
        modifier = Modifier.fillMaxSize().background(Color.Black),
        factory = { ctx ->
            // A PlayerView that handles the remote's arrows itself. dispatchKeyEvent sees every key
            // before the on-screen buttons do, so Left/Right always skip (even with controls showing).
            object : PlayerView(ctx) {
                override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                    val seek = when (event.keyCode) {
                        KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_MEDIA_REWIND -> -1
                        KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> 1
                        else -> 0
                    }
                    if (seek == 0) return super.dispatchKeyEvent(event)
                    if (event.action == KeyEvent.ACTION_DOWN) {
                        if (seek < 0) player.seekBack() else player.seekForward()
                        showController() // Shows the time bar so you can see where you are.
                    }
                    return true
                }
            }.apply {
                this.player = player
                keepScreenOn = true // Don't let the TV's screensaver start mid-film.
                setShowNextButton(false)
                setShowPreviousButton(false)
                controllerShowTimeoutMs = 3_000
                isFocusable = true
                post { requestFocus() }
            }
        },
    )

    // Save once more when the film finishes.
    LaunchedEffect(player) {
        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED) save()
            }
        })
    }
}
