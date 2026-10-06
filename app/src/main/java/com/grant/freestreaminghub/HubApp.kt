package com.grant.freestreaminghub

import android.app.Application
import com.grant.freestreaminghub.data.SettingsRepository

/**
 * Runs once when the app process starts, before any screen. It's the natural home for
 * app-wide objects that need a Context, like the settings store.
 */
class HubApp : Application() {
    override fun onCreate() {
        super.onCreate()
        settings = SettingsRepository(this)
    }

    companion object {
        /** App-wide settings (my services, quiz answers, ...). Ready before any screen opens. */
        lateinit var settings: SettingsRepository
            private set
    }
}
