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

/**
 * How big everything on screen is. Compose lays a 1080p TV out as 960x540 "dp"; these shrink
 * the app's dp so more fits. Large is the original size.
 */
enum class DisplaySize(val label: String, val scale: Float) { Compact("Compact", 0.78f), Standard("Standard", 0.86f), Large("Large", 1f) }

/** Looks and sounds only: colors, background, font and UI sounds. Nothing else changes. */
enum class ThemeId(val label: String, val tagline: String) {
    Default("Default", "Night game: charcoal and scoreboard amber"),
    Stardew("Stardew Valley", "Dusk on the farm, pixel headings, chiptune sounds"),
    StarWars("Star Wars", "Starfield, hologram blue, synth chirps"),
}

/** App settings. Defaults: Standard size, betting lines on, UI sounds on, Default theme. */
data class AppPrefs(
    val displaySize: DisplaySize = DisplaySize.Standard,
    /** Sportsbook lines and picks (Picks tab, Top picks, game pages). */
    val showBetting: Boolean = true,
    /** Soft clicks when moving around and selecting. */
    val uiSounds: Boolean = true,
    val theme: ThemeId = ThemeId.Default,
)

// One DataStore file for the whole app ("settings.preferences_pb" in the app's private storage).
// The keys match the earlier Free Streaming Hub build, so an update keeps your settings.
private val Context.dataStore by preferencesDataStore(name = "settings")

/**
 * Small settings saved on the TV with Jetpack DataStore. Reads are Flows, so screens update
 * automatically when a setting changes.
 */
class SettingsRepository(private val context: Context) {
    private val uiSoundsKey = booleanPreferencesKey("ui_sounds")
    private val displaySizeKey = stringPreferencesKey("display_size")
    private val bettingKey = booleanPreferencesKey("show_betting")
    private val teamsKey = stringSetPreferencesKey("favorite_teams")
    private val themeKey = stringPreferencesKey("theme")

    /** Teams you follow, by full name (e.g. "San Diego Padres"). */
    val favoriteTeams: Flow<Set<String>> = context.dataStore.data.map { it[teamsKey].orEmpty() }

    suspend fun setFavoriteTeam(team: String, follow: Boolean) {
        context.dataStore.edit { p ->
            val current = p[teamsKey].orEmpty()
            p[teamsKey] = if (follow) current + team else current - team
        }
    }

    val prefs: Flow<AppPrefs> = context.dataStore.data.map(::read)

    suspend fun updatePrefs(change: (AppPrefs) -> AppPrefs) {
        context.dataStore.edit { p ->
            val n = change(read(p))
            p[uiSoundsKey] = n.uiSounds
            p[displaySizeKey] = n.displaySize.name
            p[bettingKey] = n.showBetting
            p[themeKey] = n.theme.name
        }
    }

    private fun read(p: Preferences): AppPrefs {
        val d = AppPrefs()
        return AppPrefs(
            displaySize = DisplaySize.entries.firstOrNull { it.name == p[displaySizeKey] } ?: d.displaySize,
            showBetting = p[bettingKey] ?: d.showBetting,
            uiSounds = p[uiSoundsKey] ?: d.uiSounds,
            theme = ThemeId.entries.firstOrNull { it.name == p[themeKey] } ?: d.theme,
        )
    }
}
