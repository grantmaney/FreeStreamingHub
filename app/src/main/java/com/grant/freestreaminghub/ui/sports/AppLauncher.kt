package com.grant.freestreaminghub.ui.sports

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import com.grant.freestreaminghub.HubApp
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
    fun open(appName: String): LaunchResult {
        val context = HubApp.appContext
        val app = StreamingApps.appFor(appName) ?: return LaunchResult.UnknownApp(appName)
        val pm = context.packageManager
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
