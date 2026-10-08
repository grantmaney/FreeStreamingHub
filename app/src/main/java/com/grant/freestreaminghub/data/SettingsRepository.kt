package com.grant.freestreaminghub.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

enum class CaptionSize(val label: String, val scale: Float) { Small("Small", 0.8f), Medium("Medium", 1f), Large("Large", 1.3f), Huge("Extra large", 1.65f) }

enum class CaptionColor(val label: String, val argb: Long) {
    White("White", 0xFFFFFFFF), Yellow("Yellow", 0xFFFDE047), Cyan("Cyan", 0xFF67E8F9), Green("Green", 0xFF86EFAC)
}

enum class CaptionBackground(val label: String, val argb: Long) {
    None("None (outline)", 0x00000000), Translucent("See-through", 0x99000000), Solid("Solid black", 0xFF000000)
}

/**
 * How big everything on screen is. Compose lays a 1080p TV out as 960x540 "dp"; these shrink
 * the app's dp so more fits. Large is the original size.
 */
enum class DisplaySize(val label: String, val scale: Float) { Compact("Compact", 0.78f), Standard("Standard", 0.86f), Large("Large", 1f) }

/** Player settings. Defaults: auto-play on, captions off, medium white text with a see-through box. */
data class PlaybackPrefs(
    val autoplayNext: Boolean = true,
    val captionsOn: Boolean = false,
    val captionSize: CaptionSize = CaptionSize.Medium,
    val captionColor: CaptionColor = CaptionColor.White,
    val captionBackground: CaptionBackground = CaptionBackground.Translucent,
    /** Soft clicks when moving around and selecting. */
    val uiSounds: Boolean = true,
    /** Size of the whole interface (not a playback setting, but it lives on the same Settings page). */
    val displaySize: DisplaySize = DisplaySize.Standard,
    /** Sportsbook lines and picks on the Sports and game pages. */
    val showBetting: Boolean = true,
)

/** One of the viewer's streaming services, as TMDB lists it. */
data class MyService(val id: Int, val name: String, val logoPath: String?)

// One DataStore file for the whole app ("settings.preferences_pb" in the app's private storage).
private val Context.dataStore by preferencesDataStore(name = "settings")

/**
 * Small settings saved on the TV with Jetpack DataStore. Reads are Flows, so screens update
 * automatically when a setting changes (e.g. Home adds a row as soon as you pick a service).
 */
class SettingsRepository(private val context: Context) {

    private val servicesKey = stringSetPreferencesKey("my_services")
    private val autoplayKey = booleanPreferencesKey("autoplay_next")
    private val captionsOnKey = booleanPreferencesKey("captions_on")
    private val captionSizeKey = stringPreferencesKey("caption_size")
    private val captionColorKey = stringPreferencesKey("caption_color")
    private val captionBgKey = stringPreferencesKey("caption_background")
    private val uiSoundsKey = booleanPreferencesKey("ui_sounds")
    private val displaySizeKey = stringPreferencesKey("display_size")
    private val bettingKey = booleanPreferencesKey("show_betting")
    private val teamsKey = stringSetPreferencesKey("favorite_teams")

    /** Teams the viewer follows on the Sports page, by full name (e.g. "San Diego Padres"). */
    val favoriteTeams: Flow<Set<String>> = context.dataStore.data.map { it[teamsKey].orEmpty() }

    suspend fun setFavoriteTeam(team: String, follow: Boolean) {
        context.dataStore.edit { p ->
            val current = p[teamsKey].orEmpty()
            p[teamsKey] = if (follow) current + team else current - team
        }
    }

    val playback: Flow<PlaybackPrefs> = context.dataStore.data.map(::readPlayback)

    suspend fun updatePlayback(change: (PlaybackPrefs) -> PlaybackPrefs) {
        context.dataStore.edit { p ->
            val cur = readPlayback(p)
            val n = change(cur)
            p[autoplayKey] = n.autoplayNext
            p[captionsOnKey] = n.captionsOn
            p[captionSizeKey] = n.captionSize.name
            p[captionColorKey] = n.captionColor.name
            p[captionBgKey] = n.captionBackground.name
            p[uiSoundsKey] = n.uiSounds
            p[displaySizeKey] = n.displaySize.name
            p[bettingKey] = n.showBetting
        }
    }

    /** The services the viewer subscribes to, as picked in Settings. */
    val myServices: Flow<List<MyService>> = context.dataStore.data.map { prefs ->
        prefs[servicesKey].orEmpty().mapNotNull(::decode).sortedBy { it.name.lowercase() }
    }

    private fun readPlayback(p: Preferences): PlaybackPrefs {
        val d = PlaybackPrefs()
        return PlaybackPrefs(
            autoplayNext = p[autoplayKey] ?: d.autoplayNext,
            captionsOn = p[captionsOnKey] ?: d.captionsOn,
            captionSize = CaptionSize.entries.firstOrNull { it.name == p[captionSizeKey] } ?: d.captionSize,
            captionColor = CaptionColor.entries.firstOrNull { it.name == p[captionColorKey] } ?: d.captionColor,
            captionBackground = CaptionBackground.entries.firstOrNull { it.name == p[captionBgKey] } ?: d.captionBackground,
            uiSounds = p[uiSoundsKey] ?: d.uiSounds,
            displaySize = DisplaySize.entries.firstOrNull { it.name == p[displaySizeKey] } ?: d.displaySize,
            showBetting = p[bettingKey] ?: d.showBetting,
        )
    }

    suspend fun setService(service: MyService, selected: Boolean) {
        context.dataStore.edit { prefs ->
            val current = prefs[servicesKey].orEmpty().filterNot { decode(it)?.id == service.id }.toSet()
            prefs[servicesKey] = if (selected) current + encode(service) else current
        }
    }

    // DataStore preferences store simple types, so each service is saved as "id<TAB>name<TAB>logo".
    private fun encode(s: MyService) = listOf(s.id.toString(), s.name, s.logoPath.orEmpty()).joinToString("\t")

    private fun decode(raw: String): MyService? {
        val parts = raw.split("\t")
        val id = parts.getOrNull(0)?.toIntOrNull() ?: return null
        return MyService(id, parts.getOrElse(1) { "" }, parts.getOrNull(2)?.ifBlank { null })
    }
}

/**
 * True if a provider on a title is one of the viewer's services. Matches by ID, or by name so
 * "Netflix basic with Ads" counts for Netflix and "Peacock Premium Plus" for Peacock Premium.
 */
fun List<MyService>.covers(provider: WatchProvider): Boolean {
    val name = provider.name.lowercase()
    return any { mine ->
        val m = mine.name.lowercase()
        mine.id == provider.id || name.startsWith(m) || m.startsWith(name)
    }
}
