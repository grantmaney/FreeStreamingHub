package com.grant.freestreaminghub

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import com.grant.freestreaminghub.data.LibraryRepository
import com.grant.freestreaminghub.data.SettingsRepository
import com.grant.freestreaminghub.ui.components.SoundFx
import kotlinx.coroutines.launch

/**
 * Runs once when the app process starts, before any screen. It's the natural home for
 * app-wide objects that need a Context, like the settings store.
 */
class HubApp : Application() {
    override fun onCreate() {
        super.onCreate()
        appContext = this
        settings = SettingsRepository(this)
        library = LibraryRepository(this)
        SoundFx.init(this)
        appScope.launch { settings.playback.collect { SoundFx.enabled = it.uiSounds } }
        // Old builds kept every title page you opened; that history is no longer used.
        appScope.launch { library.clearOpenedHistory() }
    }

    companion object {
        /**
         * For small writes that must finish even if the screen that started them closes
         * (e.g. saving the player position on exit). Runs on a background thread.
         */
        val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        /** The application Context (safe to keep; it lives as long as the app). */
        lateinit var appContext: Application
            private set

        /** App-wide settings (my services). Ready before any screen opens. */
        lateinit var settings: SettingsRepository
            private set

        /** Watchlist, recently opened titles, and resume points. Stays on this TV. */
        lateinit var library: LibraryRepository
            private set
    }
}
