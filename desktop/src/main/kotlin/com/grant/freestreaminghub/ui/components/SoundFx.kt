package com.grant.freestreaminghub.ui.components

import javax.sound.sampled.AudioSystem
import javax.sound.sampled.Clip
import javax.sound.sampled.FloatControl
import kotlin.math.log10

/**
 * The desktop app's UI sounds: the same quiet clips as the TV app (res/raw/sfx_*.wav), kept in memory
 * as Java Sound "Clips" so they play right away. On or off in Settings, like on the TV.
 */
object SoundFx {
    private val clips: List<Clip?> by lazy {
        listOf("move", "select", "back", "tick").map { name ->
            runCatching {
                val stream = SoundFx::class.java.getResourceAsStream("/raw/sfx_$name.wav")!!.buffered()
                AudioSystem.getClip().apply { open(AudioSystem.getAudioInputStream(stream)) }
            }.getOrNull()
        }
    }
    private var lastMove = 0L

    @Volatile var enabled = true

    /** Loads the clips early, so the first sound isn't late. */
    fun init() {
        Thread { clips }.apply { isDaemon = true }.start()
    }

    /** The off-screen test tool (Snapshot.kt) runs silent: Grant heard test clicks through his speakers (2026-11-21). */
    private val silent = System.getProperty("hub.silent") == "true"

    private fun play(index: Int, volume: Float = 1f) {
        if (!enabled || silent) return
        Thread {
            val clip = clips[index] ?: return@Thread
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
        if (now - lastMove < 90) return
        lastMove = now
        play(0)
    }

    fun select() = play(1)
    fun back() = play(2)
    fun tick() = play(3)
}
