package com.grant.freestreaminghub.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.grant.freestreaminghub.HubApp
import com.grant.freestreaminghub.data.ClassicCollection
import com.grant.freestreaminghub.data.ClassicItem
import com.grant.freestreaminghub.data.Classics
import com.grant.freestreaminghub.data.Discover
import com.grant.freestreaminghub.data.DiscoverFilters
import com.grant.freestreaminghub.data.MyService
import com.grant.freestreaminghub.data.Recommender
import com.grant.freestreaminghub.data.TmdbClient
import com.grant.freestreaminghub.data.TmdbItem
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest

/**
 * One horizontal row on the home screen: TMDB posters, or (for classics) Internet Archive films.
 * [badge] is drawn on every poster; [progress] (classic id -> 0..1) draws resume bars.
 */
data class HomeRow(
    val title: String,
    val items: List<TmdbItem> = emptyList(),
    val badge: String? = null,
    val classics: List<ClassicItem> = emptyList(),
    val progress: Map<String, Float> = emptyMap(),
    /** Per-poster badges ("type-id" -> text), e.g. "97% MATCH". Wins over [badge]. */
    val badges: Map<String, String> = emptyMap(),
) {
    val isEmpty: Boolean get() = items.isEmpty() && classics.isEmpty()
}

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
    private val remoteState: Flow<HomeUiState> =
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

    /**
     * Everything started and not finished, newest first: classics from the in-app player (with
     * exact progress) and shows/movies opened in a streaming app (with the episode as a badge).
     */
    private val continueRow: Flow<HomeRow?> = combine(HubApp.library.progress, HubApp.library.started) { progress, started ->
        val open = progress.filter { it.isResumable }.take(20)
        if (open.isEmpty() && started.isEmpty()) return@combine null
        HomeRow(
            title = "Continue watching",
            classics = open.map { ClassicItem(it.id, it.title, it.year) },
            progress = open.associate { it.id to it.fraction },
            items = started.map { it.title.toItem() },
            badges = started.associate { "${it.title.mediaType}-${it.title.id}" to (it.episodeLabel ?: "CONTINUE") },
        )
    }

    /** Saved titles, newest first. */
    private val watchlistRow: Flow<HomeRow?> = HubApp.library.watchlist.map { list ->
        if (list.isEmpty()) null else HomeRow("My watchlist", items = list.map { it.toItem() })
    }

    /**
     * Remote rows plus local rows that stay live: "Continue watching" on top, and
     * "My watchlist" after the personalized rows.
     */
    val state: StateFlow<HomeUiState> = combine(remoteState, continueRow, watchlistRow) { remote, cont, watch ->
        if (remote !is HomeUiState.Success) return@combine remote
        val rows = remote.rows.toMutableList()
        watch?.let { rows.add(rows.indexOfFirst { it.title == TRENDING }.let { i -> if (i < 0) 0 else i + 1 }, it) }
        cont?.let { rows.add(0, it) }
        remote.copy(rows = rows)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState.Loading)

    fun load() {
        retries.value++
    }

    /**
     * Fetches all rows at the same time. Trending/Popular are required (if they fail, Home shows
     * Retry); service and Free rows are optional and are simply left out if they fail.
     */
    private suspend fun fetchRows(services: List<MyService>): List<HomeRow> = coroutineScope {
        val api = TmdbClient.api
        // Personalized rows; skipped entirely until there's something to go on.
        val forYou = async {
            runCatching {
                val history = HubApp.library.history.first()
                val watchlist = HubApp.library.watchlist.first()
                if (history.isEmpty() && watchlist.isEmpty()) null else Recommender.build(history, watchlist, services)
            }.getOrNull()
        }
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
        val classics = async {
            runCatching {
                // Mix two collections so the row isn't all one genre.
                val noir = async { Classics.collection(ClassicCollection.Noir, rows = 12) }
                val comedy = async { Classics.collection(ClassicCollection.Comedy, rows = 12) }
                HomeRow("Classics: play right here, free", classics = noir.await().zip(comedy.await()).flatMap { listOf(it.first, it.second) })
            }.getOrNull()
        }
        val free = async {
            runCatching { HomeRow("Free to watch", Discover.page(DiscoverFilters(freeOnly = true)).items, badge = "FREE") }
                .getOrNull()
        }
        val fy = forYou.await()
        buildList {
            fy?.topPicks?.takeIf { it.isNotEmpty() }?.let { picks ->
                add(
                    HomeRow(
                        "Top picks for you",
                        items = picks.map { it.item },
                        badges = picks.associate { "${it.item.mediaType}-${it.item.id}" to "${it.match}% MATCH" },
                    ),
                )
            }
            add(HomeRow(TRENDING, trending.await()))
            fy?.let { f ->
                if (f.because.isNotEmpty() && f.becauseTitle != null) add(HomeRow("Because you looked at ${f.becauseTitle}", f.because))
            }
            serviceRows.awaitAll().filterNotNull().filter { !it.isEmpty }.forEach(::add)
            free.await()?.takeIf { !it.isEmpty }?.let(::add)
            classics.await()?.takeIf { !it.isEmpty }?.let(::add)
            add(HomeRow("Popular movies", movies.await()))
            add(HomeRow("Popular TV", tv.await()))
        }
    }

    private companion object {
        const val TRENDING = "Trending this week"
        /** Keeps Home quick to load and scroll even if someone picks 15 services. */
        const val MAX_SERVICE_ROWS = 6
    }
}
