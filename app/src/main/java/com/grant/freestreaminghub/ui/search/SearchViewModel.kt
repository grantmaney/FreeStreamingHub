package com.grant.freestreaminghub.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.grant.freestreaminghub.data.TmdbClient
import com.grant.freestreaminghub.data.TmdbItem
import com.grant.freestreaminghub.data.Game
import com.grant.freestreaminghub.data.Sports
import com.grant.freestreaminghub.data.Team
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlin.math.ln
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

sealed interface SearchUiState {
    /** Nothing typed yet. */
    data object Idle : SearchUiState
    data object Loading : SearchUiState
    data class Results(val query: String, val items: List<TmdbItem>) : SearchUiState
    data class Error(val message: String) : SearchUiState
}

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class SearchViewModel : ViewModel() {
    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    /**
     * A pipeline that reacts to typing:
     * trim -> wait for a 400 ms pause -> skip if unchanged -> search,
     * cancelling any older search that's still running (flatMapLatest).
     */
    val state: StateFlow<SearchUiState> = _query
        .map { it.trim() }
        .debounce(250)
        .distinctUntilChanged()
        .flatMapLatest { q -> if (q.isEmpty()) flow { emit(SearchUiState.Idle) } else search(q) }
        // Eagerly: keep results while this screen is in the back stack, so returning from a
        // detail page shows them instantly instead of searching again.
        .stateIn(viewModelScope, SharingStarted.Eagerly, SearchUiState.Idle)

    /**
     * Today's and tomorrow's games for a team the query names ("dodgers", "LAD", "Green Bay"),
     * shown above the movie results. Needs 3+ letters so "the" doesn't match half the league.
     */
    val games: StateFlow<List<Game>> = _query
        .map { it.trim().lowercase() }
        .debounce(250)
        .distinctUntilChanged()
        .mapLatest { q ->
            if (q.length < 3) emptyList()
            else runCatching { Sports.games() }.getOrDefault(emptyList()).filter { g -> g.teams.any { it.matchesQuery(q) } }
                .sortedWith(compareBy<Game> { it.state.ordinal }.thenBy { it.start })
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private fun Team.matchesQuery(q: String): Boolean =
        abbr.equals(q, ignoreCase = true) ||
            name.lowercase().split(' ').any { it.startsWith(q) } ||
            name.lowercase().startsWith(q) ||
            (q.length >= 5 && q in name.lowercase())

    fun onQueryChange(newQuery: String) {
        _query.value = newQuery
    }

    /**
     * Results update on every keystroke (after a short pause). The previous results stay on
     * screen while the new ones load, so the grid doesn't flash "Searching…" each time.
     */
    private fun search(q: String) = flow {
        if (lastResults == null) emit(SearchUiState.Loading)
        emit(
            try {
                // Three pages (up to 60 titles) give the ranking a bigger pool to pick the popular ones from.
                val found = coroutineScope {
                    (1..3).map { page -> async { runCatching { TmdbClient.api.searchMulti(q, page = page).results }.getOrDefault(emptyList()) } }
                        .awaitAll().flatten()
                }
                // TMDB matches whole words, so "fro" finds nothing for Frozen. Popular titles whose
                // names start with what you typed fill that gap.
                val prefix = popularPool().filter { it.displayTitle.lowercase().startsWith(q.lowercase()) }
                val pool = (prefix + found).filter { it.mediaType == "movie" || it.mediaType == "tv" }
                    .distinctBy { "${it.mediaType}-${it.id}" }
                SearchUiState.Results(q, rank(q, pool)).also { lastResults = it }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                SearchUiState.Error("${e::class.simpleName}: ${e.message}")
            },
        )
    }

    private var lastResults: SearchUiState.Results? = null

    /** ~300 currently popular movies and shows, fetched once per session for prefix matching. */
    private var popular: List<TmdbItem>? = null

    private suspend fun popularPool(): List<TmdbItem> = popular ?: coroutineScope {
        val api = TmdbClient.api
        val movies = (1..5).map { p -> async { runCatching { api.popularMovies(p).results.map { it.copy(mediaType = "movie") } }.getOrDefault(emptyList()) } }
        val tv = (1..5).map { p -> async { runCatching { api.popularTv(p).results.map { it.copy(mediaType = "tv") } }.getOrDefault(emptyList()) } }
        val trending = async { runCatching { api.trending().results }.getOrDefault(emptyList()) }
        (movies.awaitAll().flatten() + tv.awaitAll().flatten() + trending.await()).also { if (it.isNotEmpty()) popular = it }
    }

    /**
     * Popular titles first, at every keystroke. Each result gets a score:
     *   popularity (how many people are looking at it now) + a little for how many have rated it
     *   + a bonus when a word in the title starts with what you typed
     *   + a bigger bonus for an exact title match, but only once you've typed 3+ characters
     *     (so typing "F" doesn't put a film literally called "F" first).
     * For 1-2 letters, only titles with a word starting with those letters are kept.
     */
    private fun rank(q: String, items: List<TmdbItem>): List<TmdbItem> {
        val query = q.lowercase().trim()
        fun words(t: TmdbItem) = t.displayTitle.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
        fun score(t: TmdbItem): Double {
            val title = t.displayTitle.lowercase()
            var s = ln(1 + t.popularity) + 0.35 * ln(1.0 + t.voteCount)
            if (title.startsWith(query)) s += 1.2 else if (words(t).any { it.startsWith(query) }) s += 0.8
            if (query.length >= 3 && title == query) s += 2.0
            if (t.posterPath == null) s -= 2.0
            return s
        }
        val pool = if (query.length <= 2) items.filter { t -> words(t).any { it.startsWith(query) } } else items
        return pool.sortedByDescending(::score).take(40)
    }
}
