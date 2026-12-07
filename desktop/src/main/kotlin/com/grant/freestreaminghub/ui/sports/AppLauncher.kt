package com.grant.freestreaminghub.ui.sports

import com.grant.freestreaminghub.data.Game
import com.grant.freestreaminghub.data.StreamingApps
import com.grant.freestreaminghub.data.TvApp
import java.awt.Desktop
import java.net.URI
import java.net.URLEncoder

/** What happened when we tried to open an app. */
sealed interface LaunchResult {
    data object Opened : LaunchResult
    /** We know the app, but it isn't installed (TV only; the desktop opens websites). */
    data class NotInstalled(val app: TvApp) : LaunchResult
    /** We don't know this service's app. */
    data class UnknownApp(val name: String) : LaunchResult
}

/**
 * The desktop app's AppLauncher: where the TV opens the app that carries a game ("ESPN",
 * "Peacock", …), the PC opens that service's website in the default browser.
 */
object AppLauncher {
    private val sites = mapOf(
        "ESPN" to "https://www.espn.com/watch/",
        "YouTube TV" to "https://tv.youtube.com/",
        "YouTube" to "https://www.youtube.com/",
        "Prime Video" to "https://www.amazon.com/gp/video/storefront",
        "Peacock" to "https://www.peacocktv.com/",
        "Paramount+" to "https://www.paramountplus.com/",
        "HBO Max" to "https://play.hbomax.com/",
        "Netflix" to "https://www.netflix.com/",
        "Hulu" to "https://www.hulu.com/",
        "Disney+" to "https://www.disneyplus.com/",
        "Apple TV" to "https://tv.apple.com/",
        "FOX Sports" to "https://www.foxsports.com/live",
        "NBC" to "https://www.nbc.com/live",
        "CBS" to "https://www.cbs.com/live-tv/stream/",
        "Fubo" to "https://www.fubo.tv/",
        "Sling TV" to "https://watch.sling.com/",
        "Philo" to "https://www.philo.com/",
        "MLB" to "https://www.mlb.com/tv",
        "NBA" to "https://www.nba.com/watch",
        "NHL" to "https://www.nhl.com/tv",
        "NFL" to "https://www.nfl.com/plus/",
        "The Roku Channel" to "https://therokuchannel.roku.com/",
        "Tubi" to "https://tubitv.com/",
        "Pluto TV" to "https://pluto.tv/",
    )

    /** With a [game], ESPN opens that game's page on espn.com (it has the Watch button). */
    fun open(appName: String, game: Game? = null): LaunchResult {
        val app = StreamingApps.appFor(appName)
        val gamePage = game?.takeIf { app?.appName == "ESPN" }?.let { g ->
            "https://www.espn.com/${g.league.path.substringAfter('/')}/game/_/gameId/${g.id}"
        }
        val url = gamePage ?: sites[app?.appName]
            // Not one we know: a web search for watching it.
            ?: ("https://www.google.com/search?q=" + URLEncoder.encode("watch $appName live", Charsets.UTF_8))
        return if (browse(url)) LaunchResult.Opened else LaunchResult.UnknownApp(appName)
    }

    /** There are no app stores to open on the PC. */
    @Suppress("UNUSED_PARAMETER")
    fun openStorePage(packageName: String) = Unit

    private fun browse(url: String): Boolean = runCatching { Desktop.getDesktop().browse(URI(url)) }.isSuccess
}
