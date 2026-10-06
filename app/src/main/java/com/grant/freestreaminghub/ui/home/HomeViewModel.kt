package com.grant.freestreaminghub.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.grant.freestreaminghub.HubApp
import com.grant.freestreaminghub.data.Discover
import com.grant.freestreaminghub.data.DiscoverFilters
import com.grant.freestreaminghub.data.MyService
import com.grant.freestreaminghub.data.TmdbClient
import com.grant.freestreaminghub.data.TmdbItem
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest

/** One horizontal row on the home screen. [badge] is drawn on every poster in the row. */
data class HomeRow(val title: String, val items: List<TmdbItem>, val badge: String? = null)

/** Everything the home screen can be showing. */
sealed interface HomeUiState {
    data object Loading : HomeUiState
    data class Success(val rows: List<HomeRow>, val hasServices: Boolean) : HomeUiState
    data class Error(val message: String) : HomeUiState
}

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel : ViewModel() {
    private val retries = MutableStateFlow(0)
    private var lastSuccess: HomeUiState.Success? = null

    /**
     * Rebuilds the rows whenever the viewer's services change (e.g. after visiting Settings)
     * or Retry is pressed. transformLatest cancels a load that's still running if a newer one starts.
     */
    val state: StateFlow<HomeUiState> =
        combine(HubApp.settings.myServices.distinctUntilChanged(), retries) { services, _ -> services }
            .transformLatest { services ->
                // Keep showing the old rows while refreshing, instead of flashing "Loading…".
                if (lastSuccess == null) emit(HomeUiState.Loading)
                emit(
                    try {
                        HomeUiState.Success(fetchRows(services), hasServices = services.isNotEmpty())
                            .also { lastSuccess = it }
                    } catch (e: Exception) {
                        if (e is kotlinx.coroutines.CancellationException) throw e
                        // Only the exception's type and message; never request headers.
                        lastSuccess ?: HomeUiState.Error("${e::class.simpleName}: ${e.message}")
                    },
                )
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState.Loading)

    fun load() {
        retries.value++
    }

    /**
     * Fetches all rows at the same time. Trending/Popular are required (if they fail, Home shows
     * Retry); service and Free rows are optional and are simply left out if they fail.
     */
    private suspend fun fetchRows(services: List<MyService>): List<HomeRow> = coroutineScope {
        val api = TmdbClient.api
        val trending = async { api.trending().results.filter { it.mediaType != "person" } }
        // The "popular" endpoints don't include media_type, so fill it in here.
        val movies = async { api.popularMovies().results.map { it.copy(mediaType = "movie") } }
        val tv = async { api.popularTv().results.map { it.copy(mediaType = "tv") } }
        val serviceRows = services.take(MAX_SERVICE_ROWS).map { service ->
            async {
                runCatching {
                    HomeRow("Popular on ${service.name}", Discover.page(DiscoverFilters(providerIds = listOf(service.id))).items)
                }.getOrNull()
            }
        }
        val free = async {
            runCatching { HomeRow("Free to watch", Discover.page(DiscoverFilters(freeOnly = true)).items, badge = "FREE") }
                .getOrNull()
        }
        buildList {
            add(HomeRow("Trending this week", trending.await()))
            serviceRows.awaitAll().filterNotNull().filter { it.items.isNotEmpty() }.forEach(::add)
            free.await()?.takeIf { it.items.isNotEmpty() }?.let(::add)
            add(HomeRow("Popular movies", movies.await()))
            add(HomeRow("Popular TV", tv.await()))
        }
    }

    private companion object {
        /** Keeps Home quick to load and scroll even if someone picks 15 services. */
        const val MAX_SERVICE_ROWS = 6
    }
}
