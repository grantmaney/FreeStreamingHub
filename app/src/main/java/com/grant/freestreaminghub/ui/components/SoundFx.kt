package com.grant.freestreaminghub.ui.components

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import com.grant.freestreaminghub.R

/**
 * Small UI sounds (made for this app by scripts/make_theme_sounds.py, res/raw/sfx_*.wav). One
 * quiet set for every theme: soft, short and well under a game's sound (2026-12-03; the old
 * per-theme sets were loud). SoundPool keeps the clips in memory and plays them with almost no
 * delay. Turned on or off in Settings → Display & sound.
 */
object SoundFx {
    private var pool: SoundPool? = null
    private var move = 0
    private var select = 0
    private var back = 0
    private var tick = 0
    private var lastMove = 0L

    @Volatile var enabled = true

    /** A test run that must make no sound (see HubApp's silent_test file). */
    @Volatile var silenced = false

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
        if (!enabled || silenced || id == 0) return
        pool?.play(id, volume, volume, 1, 0, 1f)
    }

    /** Focus moved. Throttled so holding an arrow is a soft patter, not a machine gun. */
    fun move() {
        val now = System.currentTimeMillis()
        if (now - lastMove < 90) return
        lastMove = now
        play(move)
    }

    fun select() = play(select)
    fun back() = play(back)
    fun tick() = play(tick)
}
