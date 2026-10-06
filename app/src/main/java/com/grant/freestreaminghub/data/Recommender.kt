package com.grant.freestreaminghub.data

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlin.math.roundToInt

/** A recommended title and how well it matches (0..100), shown as a "97% match" badge. */
data class Pick(val item: TmdbItem, val match: Int)

/** The personalized rows for Home. Any of them can be empty. */
data class ForYou(
    val topPicks: List<Pick> = emptyList(),
    val becauseTitle: String? = null,
    val because: List<TmdbItem> = emptyList(),
)

/**
 * Recommendations without a paid AI service. The idea is "collaborative filtering lite":
 *
 * 1. Seeds: titles you saved (watchlist) or opened recently.
 * 2. For each seed, ask TMDB "people who liked this also liked..." (its recommendations list).
 * 3. A candidate scores points every time a seed recommends it. Stronger signals count more
 *    (watchlist 2, recently opened 1, fading with age), plus a bonus for matching the genres
 *    you open most, and a little for being well rated.
 * 4. Titles you've already opened or saved are left out, and the best scores become "Top picks".
 */
object Recommender {
    private const val MAX_SEEDS = 8

    private data class Seed(val type: String, val id: Int, val weight: Double, val title: String?)

    suspend fun build(history: List<SavedTitle>, watchlist: List<SavedTitle>, myServices: List<MyService>): ForYou =
        coroutineScope {
            val seeds = buildList {
                watchlist.take(5).forEach { add(Seed(it.mediaType, it.id, 2.0, it.title)) }
                // Most recent first; each older one counts a bit less.
                history.take(8).forEachIndexed { i, h -> add(Seed(h.mediaType, h.id, 1.0 - i * 0.08, h.title)) }
            }.distinctBy { "${it.type}-${it.id}" }.sortedByDescending { it.weight }.take(MAX_SEEDS)

            val seen = (history + watchlist).map { it.key }.toSet()

            val recLists = seeds.map { seed ->
                async {
                    seed to runCatching {
                        val page = if (seed.type == "tv") TmdbClient.api.tvRecommendations(seed.id) else TmdbClient.api.movieRecommendations(seed.id)
                        page.results.map { it.copy(mediaType = it.mediaType ?: seed.type) }
                    }.getOrDefault(emptyList())
                }
            }.awaitAll()

            // Score every candidate.
            // "Liked" genres = the ones that show up most across all recommendations of your seeds.
            val likedIds = recLists.flatMap { it.second }.flatMap { it.genreIds }
                .groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(3).map { it.key }.toSet()
            val scores = HashMap<String, Double>()
            val items = HashMap<String, TmdbItem>()
            recLists.forEach { (seed, recs) ->
                recs.forEachIndexed { rank, item ->
                    val key = "${item.mediaType}-${item.id}"
                    if (key in seen || item.posterPath == null) return@forEachIndexed
                    // Higher in a seed's list = stronger recommendation.
                    val positionBoost = 1.0 - rank / 40.0
                    scores[key] = (scores[key] ?: 0.0) + seed.weight * positionBoost
                    items[key] = item
                }
            }
            items.forEach { (key, item) ->
                var bonus = 0.0
                if (item.genreIds.any { it in likedIds }) bonus += 0.8
                bonus += (item.voteAverage - 6.5).coerceIn(0.0, 2.0) * 0.2
                scores[key] = scores.getValue(key) + bonus
            }
            val ranked = scores.entries.sortedByDescending { it.value }.take(20)
            val best = ranked.firstOrNull()?.value ?: 1.0
            // Turn scores into a friendly 70-99% "match" relative to the best pick.
            val topPicks = ranked.map { (key, score) ->
                Pick(items.getValue(key), (70 + 29 * (score / best)).roundToInt().coerceIn(70, 99))
            }

            // "Because you watched X": the most recently opened title's recommendations.
            val lastOpened = history.firstOrNull()
            val because = recLists.firstOrNull { it.first.type == lastOpened?.mediaType && it.first.id == lastOpened.id }
                ?.second.orEmpty()
                .filter { "${it.mediaType}-${it.id}" !in seen && it.posterPath != null }
                .take(20)

            ForYou(
                topPicks = topPicks,
                becauseTitle = lastOpened?.title,
                because = because,
            )
        }
}
