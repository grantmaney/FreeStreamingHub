package com.grant.freestreaminghub.ui.components

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import com.grant.freestreaminghub.R

/**
 * Small UI sounds (generated for this app, see res/raw/sfx_*.wav). SoundPool keeps short clips
 * in memory and plays them with almost no delay, which is what makes focus sounds feel crisp.
 * Turned on or off in Settings > Playback > UI sounds.
 */
object SoundFx {
    private var pool: SoundPool? = null
    private var move = 0
    private var select = 0
    private var back = 0
    private var tick = 0
    private var lastMove = 0L

    @Volatile var enabled = true

    fun init(context: Context) {
        if (pool != null) return
        val p = SoundPool.Builder()
            .setMaxStreams(4)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
            )
            .build()
        move = p.load(context, R.raw.sfx_move, 1)
        select = p.load(context, R.raw.sfx_select, 1)
        back = p.load(context, R.raw.sfx_back, 1)
        tick = p.load(context, R.raw.sfx_tick, 1)
        pool = p
    }

    private fun play(id: Int, volume: Float = 1f) {
        if (!enabled || id == 0) return
        pool?.play(id, volume, volume, 1, 0, 1f)
    }

    /** Focus moved. Throttled so holding an arrow doesn't machine-gun. */
    fun move() {
        val now = System.currentTimeMillis()
        if (now - lastMove < 55) return
        lastMove = now
        play(move, 0.7f)
    }

    fun select() = play(select)
    fun back() = play(back, 0.8f)
    fun tick() = play(tick, 0.6f)
}
