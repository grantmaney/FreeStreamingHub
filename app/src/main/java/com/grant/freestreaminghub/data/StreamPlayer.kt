package com.grant.freestreaminghub.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * One live stream's player, as the player screens see it. The TV app plays with ExoPlayer and
 * the desktop app with VLC (each has its own MediaDataSources.kt that builds these), so the
 * player screens are the same code in both apps.
 *
 * [playing] and [buffering] are Compose state, so screens redraw when they change. Every call
 * is made on the main (UI) thread.
 */
abstract class StreamPlayer {
    var playing by mutableStateOf(false)
        protected set
    var buffering by mutableStateOf(true)
        protected set

    /**
     * Called when the stream fails (not for falling behind the broadcast, which the player fixes
     * itself by jumping back to live). [reason] is a short name like "io bad http status"; it
     * never contains the stream's URL.
     */
    var onError: ((reason: String) -> Unit)? = null

    abstract fun play()
    abstract fun pause()

    /** Back to the live edge and playing (resuming a live broadcast rejoins it, not where it paused). */
    abstract fun goLive()

    /** Reloads the same link from the live edge, after a failure. */
    abstract fun retry()

    abstract fun release()

    /** 0 = muted, 1 = full volume. */
    abstract var volume: Float

    /**
     * [maxHeight] caps the picture (720 for the small Multi-View boxes; null = no cap). [best]
     * always plays the sharpest version, whatever the speed estimate says; off lets the player
     * pick by measured speed (fewer stalls on a slow link).
     */
    abstract fun setQuality(maxHeight: Int?, best: Boolean)

    /** Numbers for the player's info box (0 when the player doesn't know). */
    abstract fun stats(): StreamStats

    /**
     * Commercial-break detection ([BreakDetector]): set true to have this player analyse its sound
     * (and picture, while on screen) every second. The TV's players do it; the desktop app's VLC
     * player doesn't, so there [onBreak] stays false.
     */
    open var detectBreaks: Boolean = false

    /**
     * Check every this many seconds (1 = every second). Multi-View sets 2-3 for boxes you're neither
     * on nor hearing: with 4 boxes, checking all of them every second (a picture copy plus two
     * models each) was more than the TV's processor could do alongside 4 videos (2026-11-21).
     */
    var breakEverySec: Int = 1

    /** The stream looks like it's on a commercial break right now (studio shows and highlights count as the game). */
    var onBreak by mutableStateOf(false)
        protected set

    /** How sure, 0..1 (for the debug readout). */
    var breakChance by mutableStateOf(0f)
        protected set
}

data class StreamStats(
    /** How fast video is arriving, bits per second. */
    val downloadBps: Long,
    /** How fast the stream needs it, bits per second. */
    val needBps: Long,
    /** Video saved up ahead of what's playing. */
    val bufferedMs: Long,
    /** The picture's height (1080 for 1080p). */
    val height: Int,
    /** Best quality forced on (see [StreamPlayer.setQuality]). */
    val best: Boolean,
)
