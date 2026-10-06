package com.grant.freestreaminghub.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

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

    /** The services the viewer subscribes to, as picked in Settings. */
    val myServices: Flow<List<MyService>> = context.dataStore.data.map { prefs ->
        prefs[servicesKey].orEmpty().mapNotNull(::decode).sortedBy { it.name.lowercase() }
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
