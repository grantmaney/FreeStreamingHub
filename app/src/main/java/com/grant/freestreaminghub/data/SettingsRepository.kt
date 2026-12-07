package com.grant.freestreaminghub.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * How big everything on screen is. Compose lays a 1080p TV out as 960x540 "dp"; these shrink
 * the app's dp so more fits. Large is the original size.
 */
enum class DisplaySize(val label: String, val scale: Float) { Compact("Compact", 0.78f), Standard("Standard", 0.86f), Large("Large", 1f) }

/** Looks and sounds only: colors, background, font and UI sounds. Nothing else changes. */
enum class ThemeId(val label: String, val tagline: String) {
    Default("Default", "Night game: graphite and scoreboard amber"),
    /** A followed team's theme: its league's look in the team's colors (see TeamThemeSpec). */
    Team("Team", "Your team's colors"),
}

/**
 * What a team theme needs to draw itself without going online: the team, its league (which
 * picks the background, font and sounds), its two colors and its logo.
 */
data class TeamThemeSpec(
    val name: String,
    val shortName: String,
    val league: League,
    val color: Long,
    val altColor: Long,
    val logo: String?,
) {
    /** Saved as one line: "league|color|altColor|shortName|logo|name". */
    fun encode() = listOf(league.name, color.toString(16), altColor.toString(16), shortName, logo.orEmpty(), name).joinToString("|")

    companion object {
        fun decode(s: String?): TeamThemeSpec? = runCatching {
            val p = s!!.split("|")
            TeamThemeSpec(p[5], p[3], League.valueOf(p[0]), p[1].toLong(16), p[2].toLong(16), p[4].ifBlank { null })
        }.getOrNull()

        /** A team from the ESPN team list, or null when ESPN has no color for it. */
        fun of(team: Team, league: League): TeamThemeSpec? {
            val c = team.color ?: return null
            return TeamThemeSpec(team.name, team.shortName.ifBlank { team.name }, league, c, team.altColor ?: 0xFFFFFFFF, team.logo)
        }
    }
}

/** App settings. Defaults: Standard size, betting lines on, UI sounds on, Default theme. */
data class AppPrefs(
    val displaySize: DisplaySize = DisplaySize.Standard,
    /** Sportsbook lines and picks (Picks tab, Top picks, game pages). */
    val showBetting: Boolean = true,
    /** Soft clicks when moving around and selecting. */
    val uiSounds: Boolean = true,
    val theme: ThemeId = ThemeId.Default,
    /** The team when [theme] is [ThemeId.Team]. */
    val teamTheme: TeamThemeSpec? = null,
    /** Full-screen streams go quiet during commercial breaks (see BreakDetector). */
    val muteCommercials: Boolean = true,
    /** Multi-View: when the game you're hearing goes to a break, sound moves to one that's on. */
    val soundFollowsGame: Boolean = true,
)

/**
 * Small settings saved with Jetpack DataStore. Reads are Flows, so screens update automatically
 * when a setting changes. [store] is the file: on the TV it's HubApp's "settings" DataStore in
 * the app's private storage; the desktop app keeps its own file in the user's folder.
 */
class SettingsRepository(private val store: DataStore<Preferences>) {
    private val uiSoundsKey = booleanPreferencesKey("ui_sounds")
    private val displaySizeKey = stringPreferencesKey("display_size")
    private val bettingKey = booleanPreferencesKey("show_betting")
    private val teamsKey = stringSetPreferencesKey("favorite_teams")
    private val themeKey = stringPreferencesKey("theme")
    private val teamThemeKey = stringPreferencesKey("team_theme")
    private val watchLogKey = stringPreferencesKey("watch_log")
    private val muteCommercialsKey = booleanPreferencesKey("mute_commercials")
    private val soundFollowsKey = booleanPreferencesKey("sound_follows_game")
    private val welcomeKey = booleanPreferencesKey("welcome_seen")

    /** Teams you follow, by full name (e.g. "San Diego Padres"). */
    val favoriteTeams: Flow<Set<String>> = store.data.map { it[teamsKey].orEmpty() }

    suspend fun setFavoriteTeam(team: String, follow: Boolean) {
        store.edit { p ->
            val current = p[teamsKey].orEmpty()
            p[teamsKey] = if (follow) current + team else current - team
            // Unfollowing the team whose theme is on removes that theme: back to Default.
            if (!follow && p[themeKey] == ThemeId.Team.name && TeamThemeSpec.decode(p[teamThemeKey])?.name == team) {
                p[themeKey] = ThemeId.Default.name
                p.remove(teamThemeKey)
            }
        }
    }

    /** Whether the first-start welcome was shown (null until the store has loaded). */
    val welcomeSeen: Flow<Boolean> = store.data.map { it[welcomeKey] ?: false }

    suspend fun setWelcomeSeen(seen: Boolean = true) { store.edit { it[welcomeKey] = seen } }

    /** Follows several teams at once (restoring a list after a reinstall). */
    suspend fun followAll(teams: Collection<String>) { store.edit { p -> p[teamsKey] = p[teamsKey].orEmpty() + teams } }

    /** What you've played and opened (ForYou uses it to order Home). */
    val watchLog: Flow<WatchLog> = store.data.map { WatchLog.decode(it[watchLogKey]) }

    /** Counts one watch: [weight] 3 for playing a stream, 1 for opening a game page. */
    suspend fun recordWatch(league: League?, teamNames: List<String>, weight: Int) {
        store.edit { p -> p[watchLogKey] = WatchLog.decode(p[watchLogKey]).plus(league, teamNames, weight).encode() }
    }

    val prefs: Flow<AppPrefs> = store.data.map(::read)

    suspend fun updatePrefs(change: (AppPrefs) -> AppPrefs) {
        store.edit { p ->
            val n = change(read(p))
            p[uiSoundsKey] = n.uiSounds
            p[displaySizeKey] = n.displaySize.name
            p[bettingKey] = n.showBetting
            p[themeKey] = n.theme.name
            n.teamTheme?.let { p[teamThemeKey] = it.encode() } ?: p.remove(teamThemeKey)
            p[muteCommercialsKey] = n.muteCommercials
            p[soundFollowsKey] = n.soundFollowsGame
        }
    }

    private fun read(p: Preferences): AppPrefs {
        val d = AppPrefs()
        return AppPrefs(
            displaySize = DisplaySize.entries.firstOrNull { it.name == p[displaySizeKey] } ?: d.displaySize,
            showBetting = p[bettingKey] ?: d.showBetting,
            uiSounds = p[uiSoundsKey] ?: d.uiSounds,
            theme = ThemeId.entries.firstOrNull { it.name == p[themeKey] }
                // A team theme without its saved team can't draw itself: fall back to Default.
                ?.takeIf { it != ThemeId.Team || TeamThemeSpec.decode(p[teamThemeKey]) != null } ?: d.theme,
            teamTheme = TeamThemeSpec.decode(p[teamThemeKey]),
            muteCommercials = p[muteCommercialsKey] ?: d.muteCommercials,
            soundFollowsGame = p[soundFollowsKey] ?: d.soundFollowsGame,
        )
    }
}
