package com.grant.freestreaminghub.ui.components

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import com.grant.freestreaminghub.R
import com.grant.freestreaminghub.data.League
import com.grant.freestreaminghub.data.ThemeId

/**
 * Small UI sounds (generated for this app, see res/raw/sfx_*.wav). SoundPool keeps short clips
 * in memory and plays them with almost no delay, which is what makes focus sounds feel crisp.
 * Turned on or off in Settings > Playback > UI sounds.
 */
object SoundFx {
    private var pool: SoundPool? = null
    /** Each sound set's ids: move, select, back, tick. Keyed by theme, or by league for team themes. */
    private val sets = mutableMapOf<String, IntArray>()
    private var lastMove = 0L

    @Volatile var enabled = true

    /** A test run that must make no sound (see HubApp's silent_test file). */
    @Volatile var silenced = false
    /** Which sound set plays (Settings → Theme). */
    @Volatile private var key = "default"

    /** Built-in themes have their own sounds; a team theme uses its league's (stick taps for hockey, …). */
    fun setTheme(theme: ThemeId, league: League?) {
        key = when (theme) {
            ThemeId.Default -> "default"
            ThemeId.Stardew -> "stardew"
            ThemeId.StarWars -> "starwars"
            ThemeId.Team -> when (league) {
                League.NFL, League.CFB -> "football"
                League.NBA, League.WNBA, League.CBB -> "basketball"
                League.NHL -> "hockey"
                League.MLB -> "baseball"
                League.MLS, League.EPL -> "soccer"
                null -> "default"
            }
        }
    }

    private val move get() = sets[key]?.get(0) ?: 0
    private val select get() = sets[key]?.get(1) ?: 0
    private val back get() = sets[key]?.get(2) ?: 0
    private val tick get() = sets[key]?.get(3) ?: 0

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
        sets["default"] = load(R.raw.sfx_move, R.raw.sfx_select, R.raw.sfx_back, R.raw.sfx_tick)
        sets["stardew"] = load(R.raw.sfx_stardew_move, R.raw.sfx_stardew_select, R.raw.sfx_stardew_back, R.raw.sfx_stardew_tick)
        sets["starwars"] = load(R.raw.sfx_starwars_move, R.raw.sfx_starwars_select, R.raw.sfx_starwars_back, R.raw.sfx_starwars_tick)
        sets["football"] = load(R.raw.sfx_football_move, R.raw.sfx_football_select, R.raw.sfx_football_back, R.raw.sfx_football_tick)
        sets["basketball"] = load(R.raw.sfx_basketball_move, R.raw.sfx_basketball_select, R.raw.sfx_basketball_back, R.raw.sfx_basketball_tick)
        sets["hockey"] = load(R.raw.sfx_hockey_move, R.raw.sfx_hockey_select, R.raw.sfx_hockey_back, R.raw.sfx_hockey_tick)
        sets["baseball"] = load(R.raw.sfx_baseball_move, R.raw.sfx_baseball_select, R.raw.sfx_baseball_back, R.raw.sfx_baseball_tick)
        sets["soccer"] = load(R.raw.sfx_soccer_move, R.raw.sfx_soccer_select, R.raw.sfx_soccer_back, R.raw.sfx_soccer_tick)
        pool = p
    }

    private fun play(id: Int, volume: Float = 1f) {
        if (!enabled || silenced || id == 0) return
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
