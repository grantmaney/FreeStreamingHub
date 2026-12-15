package com.grant.freestreaminghub

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import com.grant.freestreaminghub.data.League
import com.grant.freestreaminghub.data.TeamThemeSpec
import com.grant.freestreaminghub.data.ThemeId
import java.io.File
import kotlin.system.exitProcess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.jetbrains.skia.EncodedImageFormat

/**
 * Test tool: runs the desktop app off-screen (no window), follows a short script of key presses
 * and clicks, and saves screenshots. It's how changes get checked without a window popping up.
 *
 *   ./gradlew :desktop:snapshot -Pscript="wait 8; shot home; key Down; wait 1; shot next"
 *
 * Steps (separated by ';'):
 *  - wait <seconds>          let the app run (data loads, animations)
 *  - shot <name>             save <out>/<name>.png (out = desktop/build/snapshots)
 *  - key <name> [times]      press and release a key: Up, Down, Left, Right, Enter, Esc, Space, G
 *  - hold <name> <seconds>   hold a key down (long press)
 *  - move <x> <y>            move the mouse (pixels in the 1920x1080 picture)
 *  - click <x> <y>           left click
 *  - wheel <x> <y> <amount>  scroll the mouse wheel
 *  - theme <id> [...]        switch theme (Default, or Team <league> <color> <alt> <name> [logo])
 *  - follow <Team_Name>      follow a team (-Team_Name unfollows)
 *  - audio [seconds]         print stream sound facts for a while (streams, meter, heard): the
 *                            sound is measured, never played (these runs are silent)
 *
 * Settings for these runs live in desktop/build/snapshot-data, apart from the installed app's.
 */
@OptIn(androidx.compose.ui.InternalComposeUiApi::class)
fun main(args: Array<String>) {
    val script = args.joinToString(" ").split(';').map { it.trim() }.filter { it.isNotEmpty() }
    val out = File(System.getProperty("snapshot.out") ?: "build/snapshots").apply { mkdirs() }
    HubApp.init()
    com.grant.freestreaminghub.ui.components.PointerFocus.fromPointer = { androidx.tv.material3.DesktopPointer.recent() }
    val owner = object : LifecycleOwner, ViewModelStoreOwner {
        val registry = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
        override val lifecycle: Lifecycle get() = registry
        override val viewModelStore = ViewModelStore()
    }
    runBlocking {
        withContext(Dispatchers.Main) {
            val scene = ImageComposeScene(1920, 1080, Density(1f), coroutineContext = coroutineContext)
            scene.setContent {
                CompositionLocalProvider(LocalLifecycleOwner provides owner, LocalViewModelStoreOwner provides owner) { App() }
            }
            val source = java.awt.Canvas()
            var frame = 0L
            suspend fun run(seconds: Double) {
                val end = System.nanoTime() + (seconds * 1e9).toLong()
                do {
                    frame = System.nanoTime()
                    scene.render(frame)
                    delay(16)
                } while (System.nanoTime() < end)
            }
            fun awtKey(id: Int, name: String) {
                val key = when (name.lowercase()) {
                    "up" -> Key.DirectionUp
                    "down" -> Key.DirectionDown
                    "left" -> Key.DirectionLeft
                    "right" -> Key.DirectionRight
                    "enter" -> Key.Enter
                    "esc" -> Key.Escape
                    "space" -> Key.Spacebar
                    "tab" -> Key.Tab
                    "g" -> Key.G
                    "m" -> Key.M
                    "plus" -> Key.Equals
                    "minus" -> Key.Minus
                    else -> error("unknown key " + name)
                }
                val type = if (id == java.awt.event.KeyEvent.KEY_PRESSED) KeyEventType.KeyDown else KeyEventType.KeyUp
                val native = java.awt.event.KeyEvent(source, id, System.currentTimeMillis(), 0, (key.keyCode).toInt(), java.awt.event.KeyEvent.CHAR_UNDEFINED)
                androidx.tv.material3.DesktopPointer.clear() // as the real window does for every key
                scene.sendKeyEvent(KeyEvent(key, type, nativeEvent = native))
            }
            for (step in script) {
                val p = step.split(Regex("\\s+"))
                when (p[0]) {
                    "wait" -> run(p[1].toDouble())
                    "shot" -> {
                        run(0.1)
                        File(out, "${p[1]}.png").writeBytes(scene.render(System.nanoTime()).encodeToData(EncodedImageFormat.PNG)!!.bytes)
                        println("saved ${p[1]}.png")
                    }
                    "key" -> repeat(p.getOrNull(2)?.toInt() ?: 1) {
                        awtKey(java.awt.event.KeyEvent.KEY_PRESSED, p[1])
                        awtKey(java.awt.event.KeyEvent.KEY_RELEASED, p[1])
                        run(0.25)
                    }
                    "hold" -> {
                        val end = System.nanoTime() + (p[2].toDouble() * 1e9).toLong()
                        while (System.nanoTime() < end) {
                            awtKey(java.awt.event.KeyEvent.KEY_PRESSED, p[1])
                            run(0.05)
                        }
                        awtKey(java.awt.event.KeyEvent.KEY_RELEASED, p[1])
                        run(0.25)
                    }
                    "move" -> { scene.sendPointerEvent(PointerEventType.Move, Offset(p[1].toFloat(), p[2].toFloat())); run(0.25) }
                    "click" -> {
                        val at = Offset(p[1].toFloat(), p[2].toFloat())
                        scene.sendPointerEvent(PointerEventType.Move, at)
                        scene.sendPointerEvent(PointerEventType.Press, at, button = PointerButton.Primary)
                        run(0.05)
                        scene.sendPointerEvent(PointerEventType.Release, at, button = PointerButton.Primary)
                        run(0.3)
                    }
                    "wheel" -> {
                        scene.sendPointerEvent(PointerEventType.Scroll, Offset(p[1].toFloat(), p[2].toFloat()), scrollDelta = Offset(0f, p[3].toFloat()))
                        run(0.4)
                    }
                    "theme" -> {
                        // theme Default | Team <league> <color hex> <alt hex> <short name> [logo url]
                        val id = ThemeId.valueOf(p[1])
                        val team = if (id == ThemeId.Team) TeamThemeSpec(p[5], p[5], League.valueOf(p[2]), p[3].toLong(16) or 0xFF000000, p[4].toLong(16) or 0xFF000000, p.getOrNull(6)) else null
                        HubApp.settings.updatePrefs { it.copy(theme = id, teamTheme = team) }
                        run(1.0)
                    }
                    // follow <full team name, spaces as _> (unfollow with a leading -)
                    "follow" -> {
                        val name = p[1].removePrefix("-").replace('_', ' ')
                        HubApp.settings.setFavoriteTeam(name, !p[1].startsWith("-"))
                        run(0.5)
                    }
                    "audio" -> repeat(((p.getOrNull(1)?.toDouble() ?: 3.0) * 2).toInt()) {
                        run(0.5)
                        val a = com.grant.freestreaminghub.data.DesktopAudio
                        println("audio: streams=%d meter=%.2f volume=%.2f muted=%b sources=%s".format(a.streams, a.meter(), a.volume, a.muted, a.sources.joinToString { "(heard=%b level=%.2f out=%s loud=%s)".format(it.heard, it.level, it.output, it.loudness) }))
                    }
                    // finder: one full in-app stream search; prints counts and time only (never links)
                    "finder" -> {
                        val f = com.grant.freestreaminghub.data.StreamFinder
                        val t0 = System.currentTimeMillis()
                        val v0 = f.version.value
                        f.refreshIfStale(force = true)
                        var firstAt = 0L
                        while (System.currentTimeMillis() - t0 < 180_000) {
                            Thread.sleep(250)
                            if (firstAt == 0L && f.version.value != v0) firstAt = System.currentTimeMillis()
                            if (System.currentTimeMillis() - t0 > 1000 && !f.running) break
                        }
                        val video = f.lines.count { "|Referer=" in it }
                        println("finder: configured=%b failed=%b first=%.1fs total=%.1fs lines=%d video=%d placeholders=%d".format(
                            f.isConfigured, f.lastPassFailed, if (firstAt > 0) (firstAt - t0) / 1000.0 else -1.0,
                            (System.currentTimeMillis() - t0) / 1000.0, f.lines.size, video, f.lines.size - video))
                    }
                    // finderwhy: per game, its card state and each link's verdict + reason (never links)
                    "finderwhy" -> {
                        com.grant.freestreaminghub.data.StreamFinder.debugReport().forEach { println("why: $it") }
                    }
                    // streams: each feed line's category, title and the game it matched (never the link)
                    "streams" -> {
                        val board = com.grant.freestreaminghub.data.Sports.games()
                        val feed = (com.grant.freestreaminghub.data.LiveSportsFeedRepository.events(force = false) as? com.grant.freestreaminghub.data.LiveFeedResult.Loaded)?.events.orEmpty()
                        val byGame = com.grant.freestreaminghub.data.streamsByGame(board, feed)
                        val gameOf = byGame.flatMap { (k, list) -> list.map { it.first.id to k } }.toMap()
                        for (e in feed) {
                            val g = gameOf[e.id]?.let { k -> board.firstOrNull { it.league to it.id == k } }
                            println("stream: [%s] %s | %s -> %s".format(e.category, if (e.isBroadcast) "video" else "page", e.title,
                                g?.let { "${it.league.name} ${it.teams.joinToString(" @ ") { t -> t.shortName }} (${it.state})" } ?: "no game"))
                        }
                    }
                    else -> println("unknown step: $step")
                }
            }
            scene.close()
        }
    }
    exitProcess(0)
}
