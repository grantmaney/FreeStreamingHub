package com.grant.freestreaminghub.data

import android.content.Context
import com.grant.freestreaminghub.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.ResponseBody
import retrofit2.Retrofit
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query
import java.io.File

// ---- Streaming Availability API (movieofthenight.com) models: only the fields we use. ----

@Serializable
data class SaService(val id: String, val name: String)

@Serializable
data class SaPrice(val amount: String? = null, val currency: String? = null, val formatted: String? = null) {
    /** "$5.99" for US prices, else the API's own text (e.g. "5.99 EUR"). */
    val label: String? get() = if (currency == "USD" && amount != null) "\$$amount" else formatted

    /** The number, for sorting cheapest first. */
    val value: Double? get() = amount?.toDoubleOrNull()
}

@Serializable
data class SaOption(
    val service: SaService,
    /** free, subscription, rent, buy, or addon (e.g. an Amazon/Apple/Roku channel). */
    val type: String,
    /** Web page for the title on the service. Always present. */
    val link: String,
    /** Link straight to the video, when the service has one. */
    val videoLink: String? = null,
    val price: SaPrice? = null,
    val expiresSoon: Boolean = false,
    /** Unix seconds; last day to watch. */
    val expiresOn: Long? = null,
) {
    /** Best link to play: the video itself if known, else the title's page. */
    val playLink: String get() = videoLink ?: link
}

@Serializable
data class SaEpisode(val title: String = "", val streamingOptions: Map<String, List<SaOption>> = emptyMap())

@Serializable
data class SaSeason(
    val title: String = "",
    val streamingOptions: Map<String, List<SaOption>> = emptyMap(),
    val episodes: List<SaEpisode> = emptyList(),
)

@Serializable
data class SaShow(
    val streamingOptions: Map<String, List<SaOption>> = emptyMap(),
    val seasons: List<SaSeason> = emptyList(),
)

private interface StreamingAvailabilityApi {
    /** id is TMDB style: "movie/550" or "tv/1396". Episode granularity includes episode links. */
    @GET("shows/{type}/{id}")
    suspend fun show(
        @Path("type") type: String,
        @Path("id") id: Int,
        @Query("country") country: String = "us",
        @Query("series_granularity") granularity: String = "episode",
    ): ResponseBody
}

/** Exact play links for one title, ready to look up by app and by episode. */
class TitleLinks(private val show: SaShow) {
    private fun List<SaOption>?.forApp(pkg: String): SaOption? =
        this.orEmpty()
            .filter { StreamingApps.appFor(it.service.name)?.packageName == pkg }
            // Prefer ways that don't cost extra, and direct video links.
            .sortedWith(compareBy({ TYPE_ORDER.indexOf(it.type) }, { it.videoLink == null }))
            .firstOrNull()

    /** The best option for this title in the app with [pkg], or null. */
    fun forApp(pkg: String): SaOption? = show.streamingOptions[COUNTRY].forApp(pkg)

    /** The lowest price to "rent" or "buy" this title in the app with [pkg], or null if unknown. */
    fun price(pkg: String, type: String): SaPrice? =
        show.streamingOptions[COUNTRY].orEmpty()
            .filter { it.type == type && StreamingApps.appFor(it.service.name)?.packageName == pkg }
            .mapNotNull { it.price }
            .minByOrNull { it.value ?: Double.MAX_VALUE }

    /**
     * Link for one episode in the app with [pkg]. Seasons are matched by position (the API's
     * seasons can be titled e.g. "Miniseries"), skipping TMDB's season 0 (Specials).
     */
    fun forEpisode(pkg: String, seasonNumber: Int, episodeNumber: Int): SaOption? {
        if (seasonNumber < 1) return null
        val season = show.seasons.getOrNull(seasonNumber - 1) ?: return null
        val episode = season.episodes.getOrNull(episodeNumber - 1)
        return episode?.streamingOptions?.get(COUNTRY).forApp(pkg) ?: season.streamingOptions[COUNTRY].forApp(pkg)
    }

    private companion object {
        const val COUNTRY = "us"
        val TYPE_ORDER = listOf("free", "subscription", "addon", "rent", "buy")
    }
}

/**
 * Fetches exact links, caching each title on disk for 3 days. The free plan allows about 100
 * requests a day, so the cache keeps normal browsing far below that.
 */
object Availability {
    val isConfigured: Boolean get() = BuildConfig.STREAMING_API_KEY.isNotBlank()

    private const val CACHE_MS = 3L * 24 * 60 * 60 * 1000
    private val json = Json { ignoreUnknownKeys = true }

    private val api: StreamingAvailabilityApi by lazy {
        val rapid = BuildConfig.STREAMING_API_SOURCE.equals("rapidapi", ignoreCase = true)
        val host = "streaming-availability.p.rapidapi.com"
        // Own client and interceptor: this key is only ever sent to the availability API.
        val auth = Interceptor { chain ->
            val b = chain.request().newBuilder()
            if (rapid) {
                b.header("X-RapidAPI-Key", BuildConfig.STREAMING_API_KEY).header("X-RapidAPI-Host", host)
            } else {
                b.header("X-API-Key", BuildConfig.STREAMING_API_KEY)
            }
            chain.proceed(b.build())
        }
        Retrofit.Builder()
            .baseUrl(if (rapid) "https://$host/" else "https://api.movieofthenight.com/v4/")
            .client(OkHttpClient.Builder().addInterceptor(auth).build())
            .build()
            .create(StreamingAvailabilityApi::class.java)
    }

    /** Links for a title, or null if no key is set or the request fails (callers then open the app). */
    // Disk and network work runs on the IO thread pool so the UI never waits on it.
    suspend fun links(context: Context, mediaType: String, tmdbId: Int): TitleLinks? = withContext(Dispatchers.IO) {
        if (!isConfigured) return@withContext null
        val type = if (mediaType == "tv") "tv" else "movie"
        val file = File(context.cacheDir, "availability/$type-$tmdbId.json")
        val text = if (file.exists() && System.currentTimeMillis() - file.lastModified() < CACHE_MS) {
            file.readText()
        } else {
            runCatching { api.show(type, tmdbId).string() }.getOrNull()?.also {
                file.parentFile?.mkdirs()
                file.writeText(it)
            } ?: return@withContext null
        }
        runCatching { TitleLinks(json.decodeFromString(SaShow.serializer(), text)) }.getOrNull()
    }
}
