package com.grant.freestreaminghub.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query

/** The films after [item] in [row] (up to 10), joined for a route: what auto-play goes to next. */
fun queueAfter(item: ClassicItem, row: List<ClassicItem>): String =
    row.dropWhile { it.id != item.id }.drop(1).take(10).joinToString("|") { it.id }

/** A public-domain film from the Internet Archive. */
data class ClassicItem(val id: String, val title: String, val year: String?) {
    /** IA serves a thumbnail for every item; no key needed. */
    val imageUrl: String get() = "https://archive.org/services/img/$id"
}

/**
 * Full details plus the files to stream. [videoUrl] is null if the item has no playable MP4.
 * [captionsUrl] points to the Internet Archive's machine-made subtitles (.srt), when there are any.
 */
data class ClassicDetail(
    val item: ClassicItem,
    val description: String,
    val runtime: String?,
    val videoUrl: String?,
    val captionsUrl: String? = null,
)

/** The Internet Archive's own curated, public-domain film collections. */
enum class ClassicCollection(val id: String, val label: String) {
    Noir("Film_Noir", "Film noir"),
    Comedy("Comedy_Films", "Comedy classics"),
    SciFiHorror("SciFi_Horror", "Sci-fi & horror"),
    Silent("silent_films", "Silent era"),
}

// ---- Internet Archive JSON. Fields like year/description can be a string, number, or array. ----

@Serializable
private data class IaSearch(val response: IaResponse)

@Serializable
private data class IaResponse(val docs: List<IaDoc> = emptyList())

@Serializable
private data class IaDoc(val identifier: String, val title: JsonElement? = null, val year: JsonElement? = null)

@Serializable
private data class IaMetadata(val metadata: Map<String, JsonElement> = emptyMap(), val files: List<IaFile> = emptyList())

@Serializable
private data class IaFile(val name: String, val format: String? = null, val length: String? = null)

private interface InternetArchiveApi {
    @GET("advancedsearch.php")
    suspend fun search(
        @Query("q") query: String,
        @Query("fl[]") fields: List<String> = listOf("identifier", "title", "year"),
        @Query("sort[]") sort: String = "downloads desc",
        @Query("rows") rows: Int = 40,
        @Query("output") output: String = "json",
    ): IaSearch

    @GET("metadata/{id}")
    suspend fun metadata(@Path("id") id: String): IaMetadata
}

object Classics {
    private val json = Json { ignoreUnknownKeys = true }

    // No key: the Internet Archive API is public. This client has no interceptors at all.
    private val api: InternetArchiveApi = Retrofit.Builder()
        .baseUrl("https://archive.org/")
        .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
        .build()
        .create(InternetArchiveApi::class.java)

    /**
     * Most-watched films in a collection. Requiring a year between 1890 and 1980 filters out
     * clips, mislabeled uploads, and newer material that isn't public domain.
     */
    suspend fun collection(c: ClassicCollection, rows: Int = 40): List<ClassicItem> =
        query("collection:${c.id}", rows)

    /** Title search across all four collections (used by Search). */
    suspend fun search(text: String, rows: Int = 20): List<ClassicItem> {
        val cols = ClassicCollection.entries.joinToString(" OR ") { "collection:${it.id}" }
        val clean = text.replace(Regex("[^\\p{L}\\p{N} ]"), " ").trim()
        if (clean.isEmpty()) return emptyList()
        return query("($cols) AND title:($clean)", rows)
    }

    private suspend fun query(filter: String, rows: Int): List<ClassicItem> =
        api.search("$filter AND mediatype:movies AND year:[1890 TO 1980]", rows = rows)
            .response.docs
            .map { ClassicItem(it.identifier, it.title.text() ?: it.identifier, it.year.text()) }
            .filterNot { BLOCKED_WORDS.any { w -> it.title.lowercase().contains(w) } }
            // The same film is sometimes uploaded twice ("McLintock!" and "Mclintock").
            .distinctBy { it.title.lowercase().filter(Char::isLetterOrDigit) + it.year }

    suspend fun detail(id: String): ClassicDetail {
        val m = api.metadata(id)
        val meta = m.metadata
        // Prefer the full-quality h.264 MP4; fall back to the smaller "512Kb" MP4.
        val mp4s = m.files.filter { it.name.endsWith(".mp4", ignoreCase = true) }
        val best = mp4s.firstOrNull { it.format.equals("h.264", true) || it.format.equals("MPEG4", true) }
            ?: mp4s.firstOrNull()
        val srt = m.files.firstOrNull { it.name.endsWith(".srt", ignoreCase = true) }
        return ClassicDetail(
            item = ClassicItem(id, meta["title"].text() ?: id, meta["year"].text() ?: meta["date"].text()?.take(4)),
            description = (meta["description"].text() ?: "").stripHtml(),
            runtime = meta["runtime"].text(),
            videoUrl = best?.let { "https://archive.org/download/$id/${android.net.Uri.encode(it.name)}" },
            captionsUrl = srt?.let { "https://archive.org/download/$id/${android.net.Uri.encode(it.name)}" },
        )
    }

    /** Words that mostly mark exploitation films the collections still contain. */
    private val BLOCKED_WORDS = listOf("sex", "nude", "naked", "molester")
}

/** Reads an IA field that may be a string, number, or array of strings. */
private fun JsonElement?.text(): String? = when (this) {
    is JsonPrimitive -> content.takeIf { it.isNotBlank() && it != "null" }
    is JsonArray -> firstOrNull()?.jsonPrimitive?.content
    else -> null
}

/** IA descriptions are often HTML. Keep line breaks, drop tags and entities. */
private fun String.stripHtml(): String = this
    .replace(Regex("(?i)<br\\s*/?>|</p>"), "\n")
    .replace(Regex("<[^>]+>"), "")
    .replace("&nbsp;", " ").replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'")
    .replace(Regex("\n{3,}"), "\n\n")
    .trim()

/**
 * Finds a real poster for a classic on TMDB (by title and year). Results are remembered for the
 * session, so scrolling back doesn't search again. Returns null if TMDB has no match.
 */
object ClassicPosters {
    private val cache = java.util.concurrent.ConcurrentHashMap<String, String>()
    private const val NONE = ""

    suspend fun posterFor(item: ClassicItem): String? {
        cache[item.id]?.let { return it.ifEmpty { null } }
        // Without a year, a title-only search is too risky ("The Stranger" matches a Pirates film).
        if (item.year == null) return null
        val title = item.title
            .replace(Regex("\\(.*?\\)"), "") // "(1946)" or "( The Cabinet of Dr. Caligari )"
            .replace(Regex("(?i)\\b(full movie|colorized|restored|hd)\\b"), "")
            .trim()
        val result = runCatching {
            TmdbClient.api.searchMovie(title, item.year).results.firstOrNull { it.posterPath != null }
        }.getOrNull()
        val url = TmdbImages.poster(result?.posterPath)
        cache[item.id] = url ?: NONE
        return url
    }
}

/**
 * Downloads a classic's subtitles and fixes their timestamps. The Archive's machine-made .srt files
 * write milliseconds with two digits ("00:00:09,92" meaning 920 ms); the standard (and the player)
 * expects three, so "92" would be read as 92 ms. Returns a local file the player can load, or null.
 */
object Captions {
    private val client = okhttp3.OkHttpClient()

    suspend fun localFile(context: android.content.Context, id: String, url: String): java.io.File? =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val file = java.io.File(context.cacheDir, "captions/$id.srt")
            if (file.exists() && file.length() > 0) return@withContext file
            runCatching {
                val raw = client.newCall(okhttp3.Request.Builder().url(url).build()).execute().use { it.body.string() }
                val fixed = raw.replace(Regex("(\\d{1,2}:\\d{2}:\\d{2}),(\\d{1,3})")) { m ->
                    "${m.groupValues[1]},${m.groupValues[2].padEnd(3, '0')}"
                }
                file.parentFile?.mkdirs()
                file.writeText(fixed)
                file
            }.getOrNull()
        }
}
