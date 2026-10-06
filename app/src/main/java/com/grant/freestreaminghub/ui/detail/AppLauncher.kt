package com.grant.freestreaminghub.ui.detail

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import com.grant.freestreaminghub.data.StreamingApps
import com.grant.freestreaminghub.data.TvApp
import com.grant.freestreaminghub.data.WatchProvider

/** What happened when we tried to open a service. */
sealed interface LaunchResult {
    data object Opened : LaunchResult
    /** We know the app, but it isn't installed on this TV. */
    data class NotInstalled(val provider: WatchProvider, val app: TvApp) : LaunchResult
    /** We don't know this service's TV app; offer a Play Store search instead. */
    data class UnknownApp(val provider: WatchProvider) : LaunchResult
}

/**
 * Opens streaming apps with Android "intents" (messages asking the system to start something).
 * Phase 5 adds exact title/episode links; for now this opens the right app.
 */
object AppLauncher {

    fun open(context: Context, provider: WatchProvider): LaunchResult {
        val app = StreamingApps.appFor(provider.name) ?: return LaunchResult.UnknownApp(provider)
        val pm = context.packageManager
        // TV apps register a "leanback" launch intent; fall back to the regular one.
        val intent = pm.getLeanbackLaunchIntentForPackage(app.packageName)
            ?: pm.getLaunchIntentForPackage(app.packageName)
            ?: return LaunchResult.NotInstalled(provider, app)
        return if (start(context, intent)) LaunchResult.Opened else LaunchResult.NotInstalled(provider, app)
    }

    /** The app's page in the Play Store, so it can be installed. */
    fun openStorePage(context: Context, packageName: String) {
        start(context, Intent(Intent.ACTION_VIEW, "market://details?id=$packageName".toUri()))
    }

    /** A Play Store search, for services whose TV app we don't know. */
    fun searchStore(context: Context, query: String) {
        start(context, Intent(Intent.ACTION_VIEW, "market://search?q=${android.net.Uri.encode(query)}&c=apps".toUri()))
    }

    private fun start(context: Context, intent: Intent): Boolean = try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (e: ActivityNotFoundException) {
        false
    }
}
