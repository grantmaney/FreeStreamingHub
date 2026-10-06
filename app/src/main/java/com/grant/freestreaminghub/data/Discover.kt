package com.grant.freestreaminghub.data

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import java.time.LocalDate

enum class MediaFilter(val label: String) { All("Movies & TV"), Movies("Movies"), Tv("TV shows") }

enum class SortOption(val label: String) { Popular("Popular"), TopRated("Top rated"), Newest("Newest") }

/**
 * A friendly genre with its TMDB IDs. Movie and TV genres use different IDs (and TV merges some,
 * e.g. "Sci-Fi & Fantasy"), so each genre maps to both; null = that genre doesn't exist there.
 */
enum class Genre(val label: String, val movieId: Int?, val tvId: Int?) {
    Action("Action", 28, 10759),
    Adventure("Adventure", 12, 10759),
    Animation("Animation", 16, 16),
    Comedy("Comedy", 35, 35),
    Crime("Crime", 80, 80),
    Documentary("Documentary", 99, 99),
    Drama("Drama", 18, 18),
    Family("Family", 10751, 10751),
    Kids("Kids", 10751, 10762),
    Fantasy("Fantasy", 14, 10765),
    SciFi("Sci-Fi", 878, 10765),
    Horror("Horror", 27, null),
    Mystery("Mystery", 9648, 9648),
    Romance("Romance", 10749, null),
    Thriller("Thriller", 53, null),
    Reality("Reality", null, 10764),
    War("War", 10752, 10768),
    Western("Western", 37, 37),
}

/** Decades as year ranges; Older covers everything before 1960. */
enum class Decade(val label: String, val from: Int, val to: Int) {
    D2020s("2020s", 2020, 2029),
    D2010s("2010s", 2010, 2019),
    D2000s("2000s", 2000, 2009),
    D1990s("1990s", 1990, 1999),
    D1980s("1980s", 1980, 1989),
    D1970s("1970s", 1970, 1979),
    D1960s("1960s", 1960, 1969),
    Older("Before 1960", 1870, 1959),
}

/** Everything the Browse screen (and Home's service rows) can filter on. */
data class DiscoverFilters(
    val media: MediaFilter = MediaFilter.All,
    val genre: Genre? = null,
    val decade: Decade? = null,
    val minRating: Int? = null,
    /** TMDB provider IDs to limit results to (e.g. the viewer's services). Empty = any. */
    val providerIds: List<Int> = emptyList(),
    val freeOnly: Boolean = false,
    val sort: SortOption = SortOption.Popular,
)

object Discover {
    private const val REGION = "US"

    /**
     * One page of results. For "Movies & TV" it fetches both lists at once and interleaves them
     * (movie, show, movie, ...), so neither type crowds out the other.
     */
    suspend fun page(filters: DiscoverFilters, page: Int = 1): DiscoverPage = coroutineScope {
        val api = TmdbClient.api
        val wantMovies = filters.media != MediaFilter.Tv && (filters.genre == null || filters.genre.movieId != null)
        val wantTv = filters.media != MediaFilter.Movies && (filters.genre == null || filters.genre.tvId != null)
        val movies = async {
            if (wantMovies) api.discoverMovies(params(filters, page, isTv = false)) else null
        }
        val shows = async {
            if (wantTv) api.discoverTv(params(filters, page, isTv = true)) else null
        }
        val m = movies.await()
        val t = shows.await()
        val items = interleave(
            m?.results.orEmpty().map { it.copy(mediaType = "movie") },
            t?.results.orEmpty().map { it.copy(mediaType = "tv") },
        ).filter { it.posterPath != null } // Posterless results look broken on a TV grid.
        val lastPage = maxOf(m?.totalPages ?: 0, t?.totalPages ?: 0)
        DiscoverPage(items, hasMore = page < minOf(lastPage, 500)) // TMDB serves at most 500 pages.
    }

    private fun params(f: DiscoverFilters, page: Int, isTv: Boolean): Map<String, String> {
        val p = mutableMapOf("page" to page.toString(), "include_adult" to "false")
        val dateField = if (isTv) "first_air_date" else "primary_release_date"
        p["sort_by"] = when (f.sort) {
            SortOption.Popular -> "popularity.desc"
            SortOption.TopRated -> "vote_average.desc"
            SortOption.Newest -> "$dateField.desc"
        }
        // Top-rated lists are dominated by titles with 3 votes at 10/10 unless we require some votes.
        if (f.sort == SortOption.TopRated || f.minRating != null) p["vote_count.gte"] = "200"
        // "Newest" should mean released, not announced for 2031.
        if (f.sort == SortOption.Newest) p["$dateField.lte"] = LocalDate.now().toString()
        f.genre?.let { g -> (if (isTv) g.tvId else g.movieId)?.let { p["with_genres"] = it.toString() } }
        f.decade?.let {
            p["$dateField.gte"] = "${it.from}-01-01"
            val end = "${it.to}-12-31"
            // Keep a stricter "today" limit from Newest if it's earlier.
            p["$dateField.lte"] = minOf(p["$dateField.lte"] ?: end, end)
        }
        f.minRating?.let { p["vote_average.gte"] = it.toString() }
        if (f.providerIds.isNotEmpty() || f.freeOnly) p["watch_region"] = REGION
        if (f.providerIds.isNotEmpty()) p["with_watch_providers"] = f.providerIds.joinToString("|") // "|" = OR
        if (f.freeOnly) p["with_watch_monetization_types"] = "free|ads"
        return p
    }

    private fun <T> interleave(a: List<T>, b: List<T>): List<T> {
        val out = ArrayList<T>(a.size + b.size)
        for (i in 0 until maxOf(a.size, b.size)) {
            a.getOrNull(i)?.let(out::add)
            b.getOrNull(i)?.let(out::add)
        }
        return out
    }
}

data class DiscoverPage(val items: List<TmdbItem>, val hasMore: Boolean)
