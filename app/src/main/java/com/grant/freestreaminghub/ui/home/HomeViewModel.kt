package com.grant.freestreaminghub.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.grant.freestreaminghub.data.TmdbClient
import com.grant.freestreaminghub.data.TmdbItem
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** One horizontal row on the home screen. */
data class HomeRow(val title: String, val items: List<TmdbItem>)

/** Everything the home screen can be showing. */
sealed interface HomeUiState {
    data object Loading : HomeUiState
    data class Success(val rows: List<HomeRow>) : HomeUiState
    data class Error(val message: String) : HomeUiState
}

class HomeViewModel : ViewModel() {
    private val _state = MutableStateFlow<HomeUiState>(HomeUiState.Loading)
    val state: StateFlow<HomeUiState> = _state.asStateFlow()

    init {
        load()
    }

    fun load() {
        _state.value = HomeUiState.Loading
        viewModelScope.launch {
            _state.value = try {
                HomeUiState.Success(fetchRows())
            } catch (e: Exception) {
                // Only the exception's type and message; never request headers.
                HomeUiState.Error("${e::class.simpleName}: ${e.message}")
            }
        }
    }

    /** Fetches all rows at the same time; if any request fails, the whole load fails. */
    private suspend fun fetchRows(): List<HomeRow> = coroutineScope {
        val api = TmdbClient.api
        val trending = async { api.trending().results }
        // The "popular" endpoints don't include media_type, so fill it in here.
        val movies = async { api.popularMovies().results.map { it.copy(mediaType = "movie") } }
        val tv = async { api.popularTv().results.map { it.copy(mediaType = "tv") } }
        listOf(
            HomeRow("Trending this week", trending.await().filter { it.mediaType != "person" }),
            HomeRow("Popular movies", movies.await()),
            HomeRow("Popular TV", tv.await()),
        )
    }
}
