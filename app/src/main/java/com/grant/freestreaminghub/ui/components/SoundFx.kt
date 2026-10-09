package com.grant.freestreaminghub.ui.components

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import com.grant.freestreaminghub.R
import com.grant.freestreaminghub.data.ThemeId

/**
 * Small UI sounds (generated for this app, see res/raw/sfx_*.wav). SoundPool keeps short clips
 * in memory and plays them with almost no delay, which is what makes focus sounds feel crisp.
 * Turned on or off in Settings > Playback > UI sounds.
 */
object SoundFx {
    private var pool: SoundPool? = null
    /** Each theme's sound ids: move, select, back, tick. */
    private val sets = mutableMapOf<ThemeId, IntArray>()
    private var lastMove = 0L

    @Volatile var enabled = true
    /** Which theme's sounds play (Settings → Theme). */
    @Volatile var theme = ThemeId.Default

    private val move get() = sets[theme]?.get(0) ?: 0
    private val select get() = sets[theme]?.get(1) ?: 0
    private val back get() = sets[theme]?.get(2) ?: 0
    private val tick get() = sets[theme]?.get(3) ?: 0

    fun init(context: Context) {
        if (pool != null) return
        val p = SoundPool.Builder()
            .setMaxStreams(6)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
            )
            .build()
        fun load(vararg ids: Int) = IntArray(ids.size) { p.load(context, ids[it], 1) }
        sets[ThemeId.Default] = load(R.raw.sfx_move, R.raw.sfx_select, R.raw.sfx_back, R.raw.sfx_tick)
        sets[ThemeId.Stardew] = load(R.raw.sfx_stardew_move, R.raw.sfx_stardew_select, R.raw.sfx_stardew_back, R.raw.sfx_stardew_tick)
        sets[ThemeId.StarWars] = load(R.raw.sfx_starwars_move, R.raw.sfx_starwars_select, R.raw.sfx_starwars_back, R.raw.sfx_starwars_tick)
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
