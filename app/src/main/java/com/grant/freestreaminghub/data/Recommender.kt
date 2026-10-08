package com.grant.freestreaminghub.data

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlin.math.roundToInt

/** A recommended title and how well it matches (0..100), shown as a "97% match" on its page. */
data class Pick(val item: TmdbItem, val match: Int)

/** The personalized row for Home. Empty until you've watched something. */
data class ForYou(val topPicks: List<Pick> = emptyList())

/**
 * Recommendations from what you watch, without a paid AI service ("collaborative filtering lite"):
 *
 * 1. Seeds: titles you pressed Play on, most recent first.
 * 2. For each seed, ask TMDB "people who liked this also liked..." (its recommendations list).
 * 3. A candidate scores points every time a seed recommends it, more for recent watches and for
 *    being high on a seed's list, plus a bonus for the genres your watches share and a little
 *    for being well rated.
 * 4. Titles you've already watched (or saved to your watchlist) are left out; the best scores
 *    become "Top picks for you".
 */
object Recommender {
    private const val MAX_SEEDS = 8

    private data class Seed(val type: String, val id: Int, val weight: Double)

    suspend fun build(watched: List<SavedTitle>, exclude: Set<String> = emptySet()): ForYou = coroutineScope {
        // Most recent first; each older one counts a bit less.
        val seeds = watched.distinctBy { it.key }.take(MAX_SEEDS)
            .mapIndexed { i, w -> Seed(w.mediaType, w.id, 1.0 - i * 0.08) }

        val seen = watched.map { it.key }.toSet() + exclude

        val recLists = seeds.map { seed ->
            async {
                seed to runCatching {
                    val page = if (seed.type == "tv") TmdbClient.api.tvRecommendations(seed.id) else TmdbClient.api.movieRecommendations(seed.id)
                    page.results.map { it.copy(mediaType = it.mediaType ?: seed.type) }
                }.getOrDefault(emptyList())
            }
        }.awaitAll()

        // "Liked" genres = the ones that show up most across your watches' recommendations.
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
        ForYou(ranked.map { (key, score) -> Pick(items.getValue(key), (70 + 29 * (score / best)).roundToInt().coerceIn(70, 99)) })
    }
}
