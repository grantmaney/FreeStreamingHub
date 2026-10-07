package com.grant.freestreaminghub.data

import com.grant.freestreaminghub.HubApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/** A video file on the drive. [url] is absolute and carries no credentials. */
@Serializable
data class IndexedVideo(val url: String, val name: String, val path: String, val size: Long? = null)

@Serializable
internal data class IndexSnapshot(val builtAt: Long, val root: String, val videos: List<IndexedVideo>)

/**
 * Every video file on the drive, so a details page can look for its movie without asking the server.
 *
 * WebDAV has no search that most servers support, so this walks the folders (one PROPFIND per folder)
 * and saves the list to [file]. Lookups use the saved list; once it's older than [maxAgeMs], the next
 * lookup still answers from it and rebuilds in the background.
 */
class WebDavIndex(
    private val client: WebDavClient,
    private val file: File,
    private val maxAgeMs: Long = 6 * 60 * 60 * 1000L,
    private val clock: () -> Long = System::currentTimeMillis,
    /** Where background rebuilds run. Tests pass their own scope. */
    private val backgroundScope: kotlinx.coroutines.CoroutineScope = HubApp.appScope,
) {
    companion object {
        /** Stops the walk on a huge drive: folders deeper than this are skipped... */
        const val MAX_DEPTH = 6

        /** ...and so is everything after this many folders. */
        const val MAX_FOLDERS = 500

        /** The index for the drive in local.properties, or null if there isn't one. */
        val shared: WebDavIndex? by lazy {
            WebDavClient.fromBuildConfig()?.let { WebDavIndex(it, File(HubApp.appContext.filesDir, "webdav/index.json")) }
        }

        private val json = Json { ignoreUnknownKeys = true }
    }

    private val mutex = Mutex()
    private var snapshot: IndexSnapshot? = null
    private var rebuilding = false

    /** The best file for a movie, or null if the drive doesn't have it (or can't be reached). */
    suspend fun findMovie(titles: List<String>, year: Int?): IndexedVideo? =
        TitleMatcher.bestMovieMatch(videos(), titles, year)

    /** Every episode of a show on the drive, as (season, episode) → file. Empty if none (or no drive). */
    suspend fun findEpisodes(titles: List<String>, year: Int?): Map<Pair<Int, Int>, IndexedVideo> =
        TitleMatcher.episodeMatches(videos(), titles, year)

    /** All indexed videos. Builds the index first if there isn't one yet; empty if that fails. */
    suspend fun videos(): List<IndexedVideo> {
        val current = mutex.withLock { snapshot ?: readFromDisk()?.also { snapshot = it } }
        return when {
            current == null -> rebuild()?.videos.orEmpty()
            clock() - current.builtAt > maxAgeMs -> {
                refreshInBackground()
                current.videos
            }
            else -> current.videos
        }
    }

    private fun refreshInBackground() {
        backgroundScope.launch { rebuild() }
    }

    /** Walks the drive and saves the result. Only one walk runs at a time; null if the top folder fails. */
    internal suspend fun rebuild(): IndexSnapshot? {
        mutex.withLock {
            if (rebuilding) return snapshot
            rebuilding = true
        }
        try {
            val built = IndexSnapshot(clock(), client.rootUrl.toString(), crawl())
            mutex.withLock { snapshot = built }
            writeToDisk(built)
            return built
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return null // Drive unreachable: no button, and the next lookup tries again.
        } finally {
            mutex.withLock { rebuilding = false }
        }
    }

    /**
     * Breadth-first walk from the top folder. A folder that fails (permissions, a broken share) is
     * skipped so one bad folder doesn't lose the whole index; the top folder failing is an error.
     */
    private suspend fun crawl(): List<IndexedVideo> {
        val videos = mutableListOf<IndexedVideo>()
        val queue = ArrayDeque(listOf(client.rootUrl to 0))
        var visited = 0
        while (queue.isNotEmpty() && visited < MAX_FOLDERS) {
            val (folder, depth) = queue.removeFirst()
            visited++
            val result = client.list(folder)
            if (result.isFailure && folder == client.rootUrl) throw result.exceptionOrNull()!!
            val entries = result.getOrNull() ?: continue
            for (entry in entries) {
                if (entry.name.startsWith(".")) continue
                when {
                    entry.isFolder -> if (depth < MAX_DEPTH && client.isInside(entry.url)) queue.addLast(entry.url to depth + 1)
                    VideoFiles.isVideo(entry.name, entry.contentType) ->
                        videos += IndexedVideo(entry.url.toString(), entry.name, entry.path, entry.size)
                }
            }
        }
        return videos
    }

    /** The saved index, if it's for this drive (a changed WEBDAV_SERVER_URL starts over). */
    private suspend fun readFromDisk(): IndexSnapshot? = withContext(Dispatchers.IO) {
        runCatching { json.decodeFromString(IndexSnapshot.serializer(), file.readText()) }.getOrNull()
            ?.takeIf { it.root == client.rootUrl.toString() }
    }

    private suspend fun writeToDisk(snapshot: IndexSnapshot) = withContext(Dispatchers.IO) {
        runCatching {
            file.parentFile?.mkdirs()
            file.writeText(json.encodeToString(IndexSnapshot.serializer(), snapshot))
        }
    }
}
