package com.grant.freestreaminghub.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** How far into a classic the viewer got. */
data class WatchProgress(val id: String, val title: String, val positionMs: Long, val durationMs: Long, val updatedAt: Long) {
    val fraction: Float get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    /** Worth offering "Resume": past the opening minute and not at the credits. */
    val isResumable: Boolean get() = positionMs > 60_000 && (durationMs <= 0 || positionMs < durationMs - 120_000)
}

/** A movie or show the viewer saved or opened. Enough to draw a poster without another request. */
data class SavedTitle(val mediaType: String, val id: Int, val title: String, val posterPath: String?, val at: Long) {
    val key: String get() = "$mediaType-$id"
    fun toItem() = TmdbItem(id = id, mediaType = mediaType, title = title, posterPath = posterPath)
}

private val Context.libraryStore by preferencesDataStore(name = "library")

/**
 * Personal data kept only on this TV: watchlist, recently opened titles (which drive "For you"),
 * and resume points for classics. Each record is one tab-separated string in a string set.
 */
class LibraryRepository(private val context: Context) {
    private val progressKey = stringSetPreferencesKey("progress")
    private val watchlistKey = stringSetPreferencesKey("watchlist")
    private val historyKey = stringSetPreferencesKey("history")

    // ---- Classics resume points ----

    val progress: Flow<List<WatchProgress>> = context.libraryStore.data.map { p ->
        p[progressKey].orEmpty().mapNotNull(::decodeProgress).sortedByDescending { it.updatedAt }
    }

    suspend fun saveProgress(id: String, title: String, positionMs: Long, durationMs: Long) = edit(progressKey) { set ->
        set.filterNot { it.startsWith("$id\t") }.toSet() +
            listOf(id, positionMs, durationMs, clean(title), System.currentTimeMillis()).joinToString("\t")
    }

    // ---- Watchlist ----

    val watchlist: Flow<List<SavedTitle>> = context.libraryStore.data.map { p -> titles(p, watchlistKey) }

    suspend fun setOnWatchlist(item: SavedTitle, on: Boolean) = edit(watchlistKey) { set ->
        val rest = set.filterNot { decodeTitle(it)?.key == item.key }.toSet()
        if (on) rest + encodeTitle(item) else rest
    }

    // ---- Recently opened (drives recommendations) ----

    val history: Flow<List<SavedTitle>> = context.libraryStore.data.map { p -> titles(p, historyKey) }

    /** Records that a title's page was opened; keeps the most recent 40. */
    suspend fun recordOpened(item: SavedTitle) = edit(historyKey) { set ->
        val rest = set.mapNotNull(::decodeTitle).filterNot { it.key == item.key }
        (rest + item).sortedByDescending { it.at }.take(40).map(::encodeTitle).toSet()
    }

    // ---- helpers ----

    private suspend fun edit(key: Preferences.Key<Set<String>>, change: (Set<String>) -> Set<String>) {
        context.libraryStore.edit { it[key] = change(it[key].orEmpty()) }
    }

    private fun titles(p: Preferences, key: Preferences.Key<Set<String>>) =
        p[key].orEmpty().mapNotNull(::decodeTitle).sortedByDescending { it.at }

    private fun clean(s: String) = s.replace("\t", " ").replace("\n", " ")

    private fun encodeTitle(t: SavedTitle) =
        listOf(t.mediaType, t.id, clean(t.title), t.posterPath.orEmpty(), t.at).joinToString("\t")

    private fun decodeTitle(raw: String): SavedTitle? {
        val p = raw.split("\t")
        if (p.size < 5) return null
        return SavedTitle(p[0], p[1].toIntOrNull() ?: return null, p[2], p[3].ifBlank { null }, p[4].toLongOrNull() ?: 0)
    }

    private fun decodeProgress(raw: String): WatchProgress? {
        val p = raw.split("\t")
        if (p.size < 5) return null
        return WatchProgress(p[0], p[3], p[1].toLongOrNull() ?: return null, p[2].toLongOrNull() ?: 0, p[4].toLongOrNull() ?: 0)
    }
}
