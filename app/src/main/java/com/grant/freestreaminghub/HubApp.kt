package com.grant.freestreaminghub

import android.app.Application
import android.content.Context
import androidx.datastore.preferences.preferencesDataStore
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import com.grant.freestreaminghub.data.SettingsRepository
import com.grant.freestreaminghub.ui.components.SoundFx
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Runs once when the app process starts, before any screen. It's the natural home for
 * app-wide objects that need a Context, like the settings store.
 */
// One DataStore file for the whole app ("settings.preferences_pb" in the app's private storage).
// The keys match the earlier Free Streaming Hub build, so an update keeps your settings.
private val Context.dataStore by preferencesDataStore(name = "settings")

class HubApp : Application() {
    override fun onCreate() {
        super.onCreate()
        appContext = this
        settings = SettingsRepository(dataStore)
        SoundFx.init(this)
        appScope.launch {
            settings.prefs.collect {
                SoundFx.enabled = it.uiSounds
            }
        }
        // Followed teams, one per line, in the app's own folder on shared storage
        // (/sdcard/Android/data/<package>/files). The PC's game-time feed sync reads it over adb
        // to know when your teams play. Team names only; no permission needed.
        appScope.launch {
            // A list already there with nothing followed in the app (put back after a reinstall,
            // e.g. with adb push): follow those teams again first.
            runCatching {
                val saved = getExternalFilesDir(null)?.let { File(it, "followed_teams.txt") }?.takeIf { it.exists() }
                    ?.readLines()?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
                if (saved.isNotEmpty() && settings.favoriteTeams.first().isEmpty()) settings.followAll(saved)
            }
            settings.favoriteTeams.collect { teams ->
                runCatching {
                    val dir = getExternalFilesDir(null) ?: return@runCatching
                    File(dir, "followed_teams.txt").writeText(teams.sorted().joinToString("\n"))
                }
            }
        }
        // Debug builds: recorded games the break lab replays as live streams, from
        // files/test_streams.txt in the same folder (nothing there = nothing added).
        if (BuildConfig.DEBUG) {
            com.grant.freestreaminghub.data.LiveSportsFeedRepository.testStreams = {
                getExternalFilesDir(null)?.let { File(it, "test_streams.txt") }?.takeIf { it.exists() }?.readText()
            }
        }
        // A test run on the TV (debug or release): files/silent_test present = no stream sound and
        // no UI sounds. Only adb can put it there; delete it to get sound back.
        if (getExternalFilesDir(null)?.let { File(it, "silent_test") }?.exists() == true) {
            com.grant.freestreaminghub.data.MediaDataSources.silent = true
            SoundFx.silenced = true
        }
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

        /** App-wide settings (display, betting, sounds, followed teams). Ready before any screen opens. */
        lateinit var settings: SettingsRepository
            private set
    }
}
