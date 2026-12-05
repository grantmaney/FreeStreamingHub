package com.grant.freestreaminghub

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Alignment
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import androidx.tv.material3.DesktopPointer
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.grant.freestreaminghub.data.DesktopAudio
import com.grant.freestreaminghub.data.SettingsRepository
import com.grant.freestreaminghub.ui.components.VolumeControl
import com.grant.freestreaminghub.data.ThemeId
import com.grant.freestreaminghub.ui.AppNavigation
import com.grant.freestreaminghub.ui.components.SoundFx
import com.grant.freestreaminghub.ui.theme.AllThemeFonts
import com.grant.freestreaminghub.ui.theme.FreeStreamingHubTheme
import com.grant.freestreaminghub.ui.theme.Hub
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * The desktop app's version of the TV app's HubApp: the app-wide objects the shared screens use.
 * Settings live in %APPDATA%\HubSports (separate from the TV's, which stay on the TV).
 */
object HubApp {
    /** For small writes that must finish even if the screen that started them closes. */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** App-wide settings (display, betting, sounds, followed teams, theme). */
    lateinit var settings: SettingsRepository
        private set

    /** The app's own folder for settings (the snapshot test tool passes its own in hub.data). */
    val dataDir: File by lazy {
        (System.getProperty("hub.data")?.let(::File) ?: File(System.getenv("APPDATA") ?: System.getProperty("user.home"), "HubSports")).apply { mkdirs() }
    }

    fun init() {
        settings = SettingsRepository(PreferenceDataStoreFactory.create { File(dataDir, "settings.preferences_pb") })
        SoundFx.init()
        com.grant.freestreaminghub.data.DesktopAudio.load()
        appScope.launch {
            settings.prefs.collect {
                SoundFx.enabled = it.uiSounds
            }
        }
    }
}

/**
 * Hub Sports for Windows: the TV app's screens in a window. The TV lays its 1080p screen out as
 * 960x540 "dp"; the window does the same at any size, so everything looks just like the TV.
 *
 * Keyboard: arrows move, Enter (or Space) selects, Esc goes back, F11 full screen, M mutes
 * stream sound, + and - change its volume (the control in the bottom-right corner).
 * Mouse: pointing at something selects it like moving to it with the remote, clicking presses
 * it, the mouse's back button goes back.
 */
fun main() {
    HubApp.init()
    com.grant.freestreaminghub.ui.components.PointerFocus.fromPointer = { DesktopPointer.recent() }
    application {
        val state = rememberWindowState(size = DpSize(1280.dp, 760.dp), placement = WindowPlacement.Maximized)
        val icon = remember { javaClass.getResourceAsStream("/mipmap-xxxhdpi/ic_launcher.png")?.use { BitmapPainter(org.jetbrains.skia.Image.makeFromEncoded(it.readBytes()).toComposeImageBitmap()) } }
        Window(
            onCloseRequest = ::exitApplication,
            title = "Sports LIVE",
            icon = icon,
            state = state,
            onPreviewKeyEvent = { e ->
                DesktopPointer.clear()
                when {
                    e.type != KeyEventType.KeyDown -> false
                    e.key == Key.F11 -> {
                        state.placement = if (state.placement == WindowPlacement.Fullscreen) WindowPlacement.Maximized else WindowPlacement.Fullscreen
                        true
                    }
                    e.key == Key.Escape -> {
                        // Like the remote's Back: the click sound, then the screen's own back handling.
                        SoundFx.back()
                        false
                    }
                    else -> false
                }
            },
        ) {
            // The mouse's back button (the thumb button) works like Esc.
            LaunchedEffect(window) {
                val backButton = object : MouseAdapter() {
                    override fun mousePressed(e: MouseEvent) {
                        if (e.button == 4) pressEscape(window)
                    }
                }
                window.contentPane.components.forEach { it.addMouseListener(backButton) }
            }
            App()
        }
    }
}

/**
 * Scrolling like the TV: Android TV moves a focused item to a spot 30% in from the start of its
 * row or page (Compose's TV default); the desktop's default scrolls only until the item touches
 * the edge, which left the highlighted card clipped there (2026-11-21). Focus the mouse gave
 * doesn't scroll at all: that item is already under the pointer.
 */
@OptIn(ExperimentalFoundationApi::class)
private val TvScrolling = object : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        if (DesktopPointer.recent()) return 0f
        val target = 0.3f * containerSize
        val lead = if (size <= containerSize && containerSize - target < size) containerSize - size else target
        return offset - lead
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun App() {
    // Wait for the saved settings (a few ms) so the first frame already has your theme and size.
    val loaded by HubApp.settings.prefs.collectAsState(null)
    val prefs = loaded ?: return
    val team = prefs.teamTheme.takeIf { prefs.theme == ThemeId.Team }
    if (Hub.theme != prefs.theme || Hub.team != team) Hub.apply(prefs.theme, team)
    // Load every theme font at start-up, so switching themes never waits on a font file.
    val fonts = LocalFontFamilyResolver.current
    LaunchedEffect(Unit) { AllThemeFonts.forEach { runCatching { fonts.preload(it) } } }
    val focusManager = LocalFocusManager.current
    // When the mouse last moved anywhere (the volume control shows itself for a moment).
    var pointerMovedAt by remember { mutableLongStateOf(0L) }
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .onPointerEvent(PointerEventType.Move, PointerEventPass.Initial) { pointerMovedAt = System.currentTimeMillis() }
            // Stream volume (VolumeControl): M mutes, + and - step it. No screen uses these keys.
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (e.key) {
                    Key.M -> { DesktopAudio.toggleMute(); true }
                    Key.Equals, Key.Plus, Key.NumPadAdd -> { DesktopAudio.step(0.05f); true }
                    Key.Minus, Key.NumPadSubtract -> { DesktopAudio.step(-0.05f); true }
                    else -> false
                }
            }
            // Arrow keys move between items like the remote's D-pad (on the desktop Compose only
            // does this for Tab). Screens that handle an arrow themselves get it first.
            .onKeyEvent { e ->
                val direction = when (e.key) {
                    Key.DirectionUp -> FocusDirection.Up
                    Key.DirectionDown -> FocusDirection.Down
                    Key.DirectionLeft -> FocusDirection.Left
                    Key.DirectionRight -> FocusDirection.Right
                    else -> null
                }
                if (direction == null || e.type != KeyEventType.KeyDown) return@onKeyEvent false
                focusManager.moveFocus(direction)
                true
            },
    ) {
        // Fit a 960x540 dp "TV screen" in the window, then apply Display size (Settings).
        val tvDensity = minOf(constraints.maxWidth / 960f, constraints.maxHeight / 540f)
        val base = LocalDensity.current
        CompositionLocalProvider(
            LocalDensity provides Density(tvDensity * prefs.displaySize.scale, base.fontScale),
            LocalBringIntoViewSpec provides TvScrolling,
        ) {
            FreeStreamingHubTheme {
                Box(Modifier.fillMaxSize()) {
                    AppNavigation()
                    VolumeControl(pointerMovedAt, Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = 16.dp))
                }
            }
        }
    }
}

/** Sends the window an Esc key press, so every screen's Back handling runs. */
private fun pressEscape(window: java.awt.Window) {
    val target = window.focusOwner ?: window
    val now = System.currentTimeMillis()
    for (id in listOf(java.awt.event.KeyEvent.KEY_PRESSED, java.awt.event.KeyEvent.KEY_RELEASED)) {
        target.dispatchEvent(java.awt.event.KeyEvent(target, id, now, 0, java.awt.event.KeyEvent.VK_ESCAPE, java.awt.event.KeyEvent.CHAR_UNDEFINED))
    }
}
