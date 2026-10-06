package com.grant.freestreaminghub.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** How far into a classic the viewer got. */
data class WatchProgress(val id: String, val title: String, val positionMs: Long, val durationMs: Long, val updatedAt: Long, val year: String? = null) {
    val fraction: Float get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    /** Worth offering "Resume": past the opening minute and not at the credits. */
    val isResumable: Boolean get() = positionMs > 60_000 && (durationMs <= 0 || positionMs < durationMs - 120_000)
}

/** A movie or show the viewer saved or opened. Enough to draw a poster without another request. */
data class SavedTitle(val mediaType: String, val id: Int, val title: String, val posterPath: String?, val at: Long) {
    val key: String get() = "$mediaType-$id"
    fun toItem() = TmdbItem(id = id, mediaType = mediaType, title = title, posterPath = posterPath)
}

/**
 * A movie or show started in a streaming app (from Play). Other apps keep their own exact
 * progress, so we remember where you went: the service and, for shows, the episode.
 */
data class Started(val title: SavedTitle, val provider: String, val season: Int?, val episode: Int?) {
    /** "S2 E4", or null for movies. */
    val episodeLabel: String? get() = if (season != null && episode != null) "S$season E$episode" else null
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
    private val startedKey = stringSetPreferencesKey("started")

    // ---- Started in a streaming app ("Continue watching") ----

    val started: Flow<List<Started>> = context.libraryStore.data.map { p ->
        p[startedKey].orEmpty().mapNotNull(::decodeStarted).sortedByDescending { it.title.at }
    }

    /** Records (or updates) where a title was started; keeps the 20 most recent. */
    suspend fun recordStarted(s: Started) = edit(startedKey) { set ->
        val rest = set.mapNotNull(::decodeStarted).filterNot { it.title.key == s.title.key }
        (rest + s).sortedByDescending { it.title.at }.take(20).map(::encodeStarted).toSet()
    }

    suspend fun removeStarted(key: String) = edit(startedKey) { set ->
        set.filterNot { decodeStarted(it)?.title?.key == key }.toSet()
    }

    // ---- Classics resume points ----

    val progress: Flow<List<WatchProgress>> = context.libraryStore.data.map { p ->
        p[progressKey].orEmpty().mapNotNull(::decodeProgress).sortedByDescending { it.updatedAt }
    }

    suspend fun saveProgress(id: String, title: String, positionMs: Long, durationMs: Long, year: String? = null) = edit(progressKey) { set ->
        set.filterNot { it.startsWith("$id\t") }.toSet() +
            listOf(id, positionMs, durationMs, clean(title), System.currentTimeMillis(), year.orEmpty()).joinToString("\t")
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

    private fun encodeStarted(s: Started) =
        encodeTitle(s.title) + "\t" + listOf(clean(s.provider), s.season ?: "", s.episode ?: "").joinToString("\t")

    private fun decodeStarted(raw: String): Started? {
        val t = decodeTitle(raw) ?: return null
        val p = raw.split("\t")
        return Started(t, p.getOrElse(5) { "" }, p.getOrNull(6)?.toIntOrNull(), p.getOrNull(7)?.toIntOrNull())
    }

    /** Removes classics progress (e.g. "Remove from Continue watching"). */
    suspend fun removeProgress(id: String) = edit(progressKey) { set -> set.filterNot { it.startsWith("$id\t") }.toSet() }

    private fun decodeProgress(raw: String): WatchProgress? {
        val p = raw.split("\t")
        if (p.size < 5) return null
        return WatchProgress(p[0], p[3], p[1].toLongOrNull() ?: return null, p[2].toLongOrNull() ?: 0, p[4].toLongOrNull() ?: 0, p.getOrNull(5)?.ifBlank { null })
    }
}
