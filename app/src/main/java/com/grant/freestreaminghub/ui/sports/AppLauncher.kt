package com.grant.freestreaminghub.ui.sports

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import android.app.SearchManager
import com.grant.freestreaminghub.HubApp
import com.grant.freestreaminghub.data.Game
import com.grant.freestreaminghub.data.StreamingApps
import com.grant.freestreaminghub.data.TvApp

/** What happened when we tried to open an app. */
sealed interface LaunchResult {
    data object Opened : LaunchResult
    /** We know the app, but it isn't installed on this TV. */
    data class NotInstalled(val app: TvApp) : LaunchResult
    /** We don't know this service's TV app. */
    data class UnknownApp(val name: String) : LaunchResult
}

/**
 * Opens the TV app that carries a game ("ESPN", "Peacock", …) with an Android "intent" (a message
 * asking the system to start something), or its Play Store page if it isn't installed.
 * The desktop app has its own AppLauncher that opens the service's website instead.
 */
object AppLauncher {
    /**
     * Opens [appName]; with a [game], straight to that game where the app allows it:
     *  - YouTube TV takes Android's "play from search" request (what Google Assistant uses for
     *    "play the Steelers game on YouTube TV"), with the two teams as the search.
     *  - ESPN takes its own sportscenter:// links with ESPN's game id (the id this app already has).
     * Others (Peacock, Prime Video, HBO Max...) only take their own addresses, which need ids ESPN
     * doesn't give, so they open on their home screen. Read from the TV's apps 2026-12-06.
     */
    fun open(appName: String, game: Game? = null): LaunchResult {
        val context = HubApp.appContext
        val app = StreamingApps.appFor(appName) ?: return LaunchResult.UnknownApp(appName)
        val pm = context.packageManager
        if (game != null) {
            val direct = when (app.appName) {
                "YouTube TV" -> Intent("android.media.action.MEDIA_PLAY_FROM_SEARCH")
                    .putExtra(SearchManager.QUERY, "${game.away.name} vs ${game.home.name}")
                "ESPN" -> Intent(Intent.ACTION_VIEW, (
                    "sportscenter://x-callback-url/showGame?gameId=${game.id}" +
                        "&sportName=${game.league.path.substringBefore('/')}&leagueAbbrev=${game.league.path.substringAfter('/')}"
                    ).toUri())
                else -> null
            }?.setPackage(app.packageName)
            if (direct != null && direct.resolveActivity(pm) != null && start(context, direct)) return LaunchResult.Opened
        }
        // TV apps register a "leanback" launch intent; fall back to the regular one.
        val intent = pm.getLeanbackLaunchIntentForPackage(app.packageName)
            ?: pm.getLaunchIntentForPackage(app.packageName)
            ?: return LaunchResult.NotInstalled(app)
        return if (start(context, intent)) LaunchResult.Opened else LaunchResult.NotInstalled(app)
    }

    /** The app's page in the Play Store, so it can be installed. */
    fun openStorePage(packageName: String) {
        start(HubApp.appContext, Intent(Intent.ACTION_VIEW, "market://details?id=$packageName".toUri()))
    }

    private fun start(context: Context, intent: Intent): Boolean = try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (e: ActivityNotFoundException) {
        false
    }
}
