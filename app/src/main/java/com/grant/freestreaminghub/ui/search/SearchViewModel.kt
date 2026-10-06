package com.grant.freestreaminghub.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.grant.freestreaminghub.data.TmdbClient
import com.grant.freestreaminghub.data.TmdbItem
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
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
        .debounce(400)
        .distinctUntilChanged()
        .flatMapLatest { q -> if (q.isEmpty()) flow { emit(SearchUiState.Idle) } else search(q) }
        // Eagerly: keep results while this screen is in the back stack, so returning from a
        // detail page shows them instantly instead of searching again.
        .stateIn(viewModelScope, SharingStarted.Eagerly, SearchUiState.Idle)

    fun onQueryChange(newQuery: String) {
        _query.value = newQuery
    }

    private fun search(q: String) = flow {
        emit(SearchUiState.Loading)
        emit(
            try {
                val items = rank(q, TmdbClient.api.searchMulti(q).results.filter { it.mediaType == "movie" || it.mediaType == "tv" })
                SearchUiState.Results(q, items)
            } catch (e: Exception) {
                SearchUiState.Error("${e::class.simpleName}: ${e.message}")
            },
        )
    }

    /**
     * TMDB returns text-relevance order, which often puts obscure titles first. Re-rank so that
     * titles matching what you typed come first, and within those the popular ones win:
     * exact title > starts with the query > contains it > the rest, each group by popularity.
     * Titles almost nobody has rated (likely obscure or unreleased) drop to the end.
     */
    private fun rank(q: String, items: List<TmdbItem>): List<TmdbItem> {
        val query = q.lowercase().trim()
        fun tier(t: TmdbItem): Int {
            val title = t.displayTitle.lowercase()
            return when {
                title == query -> 0
                title.startsWith(query) -> 1
                title.contains(query) -> 2
                else -> 3
            }
        }
        return items.sortedWith(
            compareBy<TmdbItem>({ if (it.voteCount < 20 && it.popularity < 5) 1 else 0 }, ::tier)
                .thenByDescending { it.popularity },
        )
    }
}
