package com.grant.freestreaminghub.ui.components

import com.grant.freestreaminghub.data.League
import com.grant.freestreaminghub.data.ThemeId
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.Clip
import javax.sound.sampled.FloatControl
import kotlin.math.log10

/**
 * The desktop app's UI sounds: the same clips as the TV app (res/raw/sfx_*.wav), kept in memory
 * as Java Sound "Clips" so they play right away. On or off in Settings, like on the TV.
 */
object SoundFx {
    /** Each theme's clips, loaded the first time they're needed: move, select, back, tick. */
    private val sets = mutableMapOf<String, List<Clip?>>()
    private var lastMove = 0L

    @Volatile var enabled = true
    @Volatile private var key = "default"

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

    /** Loads the default set early, so the first sound isn't late. */
    fun init() {
        Thread { clips("default") }.apply { isDaemon = true }.start()
    }

    @Synchronized
    private fun clips(set: String): List<Clip?> = sets.getOrPut(set) {
        val prefix = if (set == "default") "sfx_" else "sfx_${set}_"
        listOf("move", "select", "back", "tick").map { name ->
            runCatching {
                val stream = SoundFx::class.java.getResourceAsStream("/raw/$prefix$name.wav")!!.buffered()
                AudioSystem.getClip().apply { open(AudioSystem.getAudioInputStream(stream)) }
            }.getOrNull()
        }
    }

    /** The off-screen test tool (Snapshot.kt) runs silent: Grant heard test clicks through his speakers (2026-11-21). */
    private val silent = System.getProperty("hub.silent") == "true"

    private fun play(index: Int, volume: Float = 1f) {
        if (!enabled || silent) return
        val set = key
        Thread {
            val clip = clips(set)[index] ?: return@Thread
            synchronized(clip) {
                runCatching {
                    (clip.getControl(FloatControl.Type.MASTER_GAIN) as FloatControl).value = 20f * log10(volume.coerceIn(0.01f, 1f))
                }
                clip.stop()
                clip.framePosition = 0
                clip.start()
            }
        }.apply { isDaemon = true }.start()
    }

    /** Focus moved. Throttled so holding an arrow doesn't machine-gun. */
    fun move() {
        val now = System.currentTimeMillis()
        if (now - lastMove < 55) return
        lastMove = now
        play(0, 0.7f)
    }

    fun select() = play(1)
    fun back() = play(2, 0.8f)
    fun tick() = play(3, 0.6f)
}
