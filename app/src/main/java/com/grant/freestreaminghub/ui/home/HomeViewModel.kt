package com.grant.freestreaminghub.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.grant.freestreaminghub.HubApp
import com.grant.freestreaminghub.data.ClassicCollection
import com.grant.freestreaminghub.data.ClassicItem
import com.grant.freestreaminghub.data.Classics
import com.grant.freestreaminghub.data.Discover
import com.grant.freestreaminghub.data.DiscoverFilters
import com.grant.freestreaminghub.data.Access
import com.grant.freestreaminghub.data.MatchScores
import com.grant.freestreaminghub.data.MediaFilter
import com.grant.freestreaminghub.data.MyService
import com.grant.freestreaminghub.data.SortOption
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
import kotlinx.coroutines.launch
import com.grant.freestreaminghub.data.GameState
import com.grant.freestreaminghub.data.Game
import com.grant.freestreaminghub.data.Sports
import com.grant.freestreaminghub.data.SavedTitle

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
            items = full(started.map { it.title }),
            badges = started.associate { "${it.title.mediaType}-${it.title.id}" to (it.episodeLabel ?: "CONTINUE") },
        )
    }

    // Saved titles only keep a name and poster. Fill in the rest (backdrop, year, rating,
    // description) for the hero, once per title per session, all at the same time.
    private val details = java.util.concurrent.ConcurrentHashMap<String, TmdbItem>()

    private suspend fun full(titles: List<SavedTitle>): List<TmdbItem> = coroutineScope {
        titles.map { t ->
            async {
                details[t.key] ?: runCatching {
                    val d = if (t.mediaType == "tv") TmdbClient.api.tvDetail(t.id, "") else TmdbClient.api.movieDetail(t.id, "")
                    TmdbItem(
                        id = t.id, mediaType = t.mediaType, title = t.title,
                        posterPath = t.posterPath ?: d.posterPath, backdropPath = d.backdropPath, overview = d.overview,
                        releaseDate = d.releaseDate, firstAirDate = d.firstAirDate, voteAverage = d.voteAverage,
                    )
                }.getOrNull()?.also { details[t.key] = it } ?: t.toItem()
            }
        }.awaitAll()
    }

    /** Saved titles, newest first. */
    private val watchlistRow: Flow<HomeRow?> = HubApp.library.watchlist.map { list ->
        if (list.isEmpty()) null else HomeRow("My watchlist", items = full(list))
    }

    /**
     * Remote rows plus local rows that stay live: "Continue watching" on top, and
     * "My watchlist" after the personalized rows.
     */
    val state: StateFlow<HomeUiState> = combine(remoteState, continueRow, watchlistRow) { remote, cont, watch ->
        if (remote !is HomeUiState.Success) return@combine remote
        val rows = remote.rows.toMutableList()
        watch?.let { rows.add(rows.indexOfFirst { it.title == TRENDING || it.title == TRENDING_MINE }.let { i -> if (i < 0) 0 else i + 1 }, it) }
        cont?.let { rows.add(0, it) }
        remote.copy(rows = rows)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState.Loading)

    fun load() {
        retries.value++
    }

    /** Today's games (all leagues), refreshed every minute while Home is on screen. */
    private val sportsToday: StateFlow<List<Game>> = kotlinx.coroutines.flow.flow {
        while (true) {
            emit(runCatching { Sports.games() }.getOrDefault(emptyList()))
            kotlinx.coroutines.delay(60_000)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** How many games are live right now (the badge on the Sports tab). */
    val liveCount: StateFlow<Int> = sportsToday.map { games -> games.count { it.state == GameState.Live } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    /**
     * Games today for teams you follow (live first), for a "Your teams today" row on Home. Empty
     * when none of them play today, so the row only appears when it's useful.
     */
    val teamGames: StateFlow<List<Game>> = combine(sportsToday, HubApp.settings.favoriteTeams) { games, favs ->
        val today = java.time.LocalDate.now()
        games.filter { it.involves(favs) && (it.state == GameState.Live || it.start?.toLocalDate() == today) }
            .sortedWith(compareBy<Game> { it.state.ordinal }.thenBy { it.start })
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /**
     * "Surprise me": a random well-rated title from what Home is showing (so it's on your
     * services when you've picked them), avoiding the last few surprises.
     */
    fun surprise(): TmdbItem? {
        val rows = (state.value as? HomeUiState.Success)?.rows.orEmpty().filter { it.title != "Continue watching" }
        val pool = rows.flatMap { it.items }.distinctBy { "${it.mediaType}-${it.id}" }
        val good = pool.filter { it.voteAverage >= 7.0 && "${it.mediaType}-${it.id}" !in recentSurprises }.ifEmpty { pool }
        return good.randomOrNull()?.also {
            recentSurprises.add("${it.mediaType}-${it.id}")
            if (recentSurprises.size > 10) recentSurprises.removeAt(0)
        }
    }

    private val recentSurprises = mutableListOf<String>()

    /** Takes a title off Continue watching: a classic ([classicId]) or a streaming title ("tv-1234"). */
    fun removeFromContinue(classicId: String?, titleKey: String?) {
        HubApp.appScope.launch {
            classicId?.let { HubApp.library.removeProgress(it) }
            titleKey?.let { HubApp.library.removeStarted(it) }
        }
    }

    /**
     * Fetches all rows at the same time. With services picked in Settings, every row is limited
     * to titles you can actually watch: on one of your services, or free. Without services,
     * Home shows everything (and a tip to pick them).
     */
    private suspend fun fetchRows(services: List<MyService>): List<HomeRow> = coroutineScope {
        val api = TmdbClient.api
        val mine = services.isNotEmpty()
        val ids = services.map { it.id }
        suspend fun watchable(items: List<TmdbItem>) = if (mine) Access.filter(items, services) else items

        val forYou = async {
            runCatching {
                val history = HubApp.library.history.first()
                val watchlist = HubApp.library.watchlist.first()
                if (history.isEmpty() && watchlist.isEmpty()) null else Recommender.build(history, watchlist, services)
            }.getOrNull()
        }
        val trending = async { watchable(api.trending().results.filter { it.mediaType != "person" }) }
        // On your services: discover filtered by your providers. Otherwise the plain popular lists.
        val movies = async {
            if (mine) Discover.page(DiscoverFilters(media = MediaFilter.Movies, providerIds = ids)).items
            else api.popularMovies().results.map { it.copy(mediaType = "movie") }
        }
        val tv = async {
            if (mine) Discover.page(DiscoverFilters(media = MediaFilter.Tv, providerIds = ids)).items
            else api.popularTv().results.map { it.copy(mediaType = "tv") }
        }
        val newest = async {
            if (!mine) null else runCatching {
                HomeRow("New on your services", Discover.page(DiscoverFilters(providerIds = ids, sort = SortOption.Newest)).items)
            }.getOrNull()
        }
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
        // Match scores are shown on a title's page, not on the posters.
        fy?.topPicks?.forEach { MatchScores.byKey["${it.item.mediaType}-${it.item.id}"] = it.match }
        val picks = fy?.topPicks?.map { it.item }?.let { watchable(it) }.orEmpty()
        val because = fy?.because?.let { watchable(it) }.orEmpty()
        buildList {
            if (picks.isNotEmpty()) add(HomeRow("Top picks for you", items = picks))
            add(HomeRow(if (mine) TRENDING_MINE else TRENDING, trending.await()))
            newest.await()?.takeIf { !it.isEmpty }?.let(::add)
            if (because.isNotEmpty() && fy?.becauseTitle != null) add(HomeRow("Because you looked at ${fy.becauseTitle}", because))
            serviceRows.awaitAll().filterNotNull().filter { !it.isEmpty }.forEach(::add)
            free.await()?.takeIf { !it.isEmpty }?.let(::add)
            classics.await()?.takeIf { !it.isEmpty }?.let(::add)
            add(HomeRow(if (mine) "Movies on your services" else "Popular movies", movies.await()))
            add(HomeRow(if (mine) "Shows on your services" else "Popular TV", tv.await()))
        }.filter { !it.isEmpty }
    }

    private companion object {
        const val TRENDING = "Trending this week"
        const val TRENDING_MINE = "Trending on your services"
        /** Keeps Home quick to load and scroll even if someone picks 15 services. */
        const val MAX_SERVICE_ROWS = 6
    }
}
