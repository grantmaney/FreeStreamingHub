package com.grant.freestreaminghub.ui.detail

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.grant.freestreaminghub.HubApp
import com.grant.freestreaminghub.data.Availability
import com.grant.freestreaminghub.data.IndexedVideo
import com.grant.freestreaminghub.data.WebDavIndex
import com.grant.freestreaminghub.data.TitleLinks
import com.grant.freestreaminghub.data.SavedTitle
import com.grant.freestreaminghub.data.Started
import com.grant.freestreaminghub.data.TmdbClient
import com.grant.freestreaminghub.data.TmdbDetail
import com.grant.freestreaminghub.data.TmdbEpisode
import com.grant.freestreaminghub.data.WatchGroup
import com.grant.freestreaminghub.data.toGroups
import com.grant.freestreaminghub.ui.DetailRoute
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Country for watch providers. Phase 4 makes this a setting. */
private const val REGION = "US"

sealed interface DetailUiState {
    data object Loading : DetailUiState
    data class Success(
        val detail: TmdbDetail,
        val mediaType: String,
        /** Ways to watch in the US, or null if that part failed to load. Empty = nowhere. */
        val watchGroups: List<WatchGroup>?,
    ) : DetailUiState
    data class Error(val message: String) : DetailUiState
}

/** The episode list for the selected season of a TV show. */
sealed interface EpisodesUiState {
    data object Loading : EpisodesUiState
    data class Loaded(val episodes: List<TmdbEpisode>) : EpisodesUiState
    data class Error(val message: String) : EpisodesUiState
}

/**
 * Navigation puts the route's arguments into SavedStateHandle;
 * toRoute() turns them back into a DetailRoute.
 */
class DetailViewModel(savedStateHandle: SavedStateHandle) : ViewModel() {
    private val route = savedStateHandle.toRoute<DetailRoute>()

    private val _state = MutableStateFlow<DetailUiState>(DetailUiState.Loading)
    val state: StateFlow<DetailUiState> = _state.asStateFlow()

    /** Season currently shown (TV only), or null before details load / for movies. */
    private val _selectedSeason = MutableStateFlow<Int?>(null)
    val selectedSeason: StateFlow<Int?> = _selectedSeason.asStateFlow()

    /** Exact play links from the availability API; null until loaded, or if there's no key. */
    private val _links = MutableStateFlow<TitleLinks?>(null)
    val links: StateFlow<TitleLinks?> = _links.asStateFlow()

    /** This movie's file on the WebDAV drive, once found; null if there's no drive or no match. */
    private val _driveMatch = MutableStateFlow<IndexedVideo?>(null)
    val driveMatch: StateFlow<IndexedVideo?> = _driveMatch.asStateFlow()

    /** A show's episodes on the drive, as (season, episode) → file; empty for movies or with no drive. */
    private val _driveEpisodes = MutableStateFlow<Map<Pair<Int, Int>, IndexedVideo>>(emptyMap())
    val driveEpisodes: StateFlow<Map<Pair<Int, Int>, IndexedVideo>> = _driveEpisodes.asStateFlow()

    private val _episodes = MutableStateFlow<EpisodesUiState>(EpisodesUiState.Loading)
    val episodes: StateFlow<EpisodesUiState> = _episodes.asStateFlow()

    // Seasons already fetched, so switching back to one is instant (and saves API calls).
    private val seasonCache = mutableMapOf<Int, List<TmdbEpisode>>()
    private var seasonJob: Job? = null

    init {
        load()
    }

    /** When Play last sent the viewer to another app (Compose state, so the page updates). */
    var playedAt by androidx.compose.runtime.mutableLongStateOf(0L)

    /** Where this title was last started in a streaming app, or null. */
    val started: StateFlow<Started?> = HubApp.library.started
        .map { list -> list.firstOrNull { it.title.mediaType == route.mediaType && it.title.id == route.id } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Remembers that Play sent the viewer to [provider] (and which episode), for Continue watching. */
    fun recordStarted(provider: String, season: Int?, episode: Int?) {
        val detail = (state.value as? DetailUiState.Success)?.detail ?: return
        HubApp.appScope.launch {
            // Wait until the other app is on screen, so the button doesn't flip to "Continue" first.
            kotlinx.coroutines.delay(1_500)
            HubApp.library.recordStarted(Started(detail.toSaved(route.mediaType), provider, season, episode))
        }
    }

    fun removeStarted() {
        HubApp.appScope.launch { HubApp.library.removeStarted("${route.mediaType}-${route.id}") }
    }

    /** Whether this title is on the watchlist. */
    val onWatchlist: StateFlow<Boolean> = HubApp.library.watchlist
        .map { list -> list.any { it.mediaType == route.mediaType && it.id == route.id } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    fun toggleWatchlist() {
        val detail = (state.value as? DetailUiState.Success)?.detail ?: return
        val add = !onWatchlist.value
        viewModelScope.launch { HubApp.library.setOnWatchlist(detail.toSaved(route.mediaType), add) }
    }

    /** Shows a season's episodes, fetching them the first time. */
    fun selectSeason(seasonNumber: Int) {
        if (_selectedSeason.value == seasonNumber && _episodes.value is EpisodesUiState.Loaded) return
        _selectedSeason.value = seasonNumber
        seasonCache[seasonNumber]?.let {
            _episodes.value = EpisodesUiState.Loaded(it)
            return
        }
        _episodes.value = EpisodesUiState.Loading
        seasonJob?.cancel() // Only the latest selection matters.
        seasonJob = viewModelScope.launch {
            _episodes.value = try {
                val episodes = TmdbClient.api.tvSeason(route.id, seasonNumber).episodes
                seasonCache[seasonNumber] = episodes
                EpisodesUiState.Loaded(episodes)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                EpisodesUiState.Error("${e::class.simpleName}: ${e.message}")
            }
        }
    }

    /**
     * Looks for this title on the drive: the movie's file ([driveMatch]) or, for a show, every episode
     * at once ([driveEpisodes]), so switching seasons needs no new lookup. Quiet on failure: no drive, no button.
     */
    private fun findOnDrive(detail: TmdbDetail, isTv: Boolean) {
        val index = WebDavIndex.shared ?: return
        viewModelScope.launch {
            val year = detail.year?.toIntOrNull()
            try {
                if (isTv) {
                    _driveEpisodes.value = index.findEpisodes(listOfNotNull(detail.name, detail.originalName).distinct(), year)
                } else {
                    _driveMatch.value = index.findMovie(listOfNotNull(detail.title, detail.originalTitle).distinct(), year)
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
            }
        }
    }

    fun load() {
        _state.value = DetailUiState.Loading
        viewModelScope.launch {
            _state.value = try {
                coroutineScope {
                    val api = TmdbClient.api
                    val isTv = route.mediaType == "tv"
                    // Start both requests at once; the providers request is optional.
                    val detail = async { if (isTv) api.tvDetail(route.id) else api.movieDetail(route.id) }
                    val providers = async {
                        runCatching {
                            val response = if (isTv) api.tvWatchProviders(route.id) else api.movieWatchProviders(route.id)
                            response.results[REGION]?.toGroups().orEmpty()
                        }.getOrNull()
                    }
                    val loaded = detail.await()
                    // Remember that this title was opened; it feeds "For you" on Home.
                    HubApp.appScope.launch { HubApp.library.recordOpened(loaded.toSaved(route.mediaType)) }
                    // Exact links load in the background; Play works (opening the app) until they arrive.
                    if (_links.value == null) {
                        viewModelScope.launch { _links.value = Availability.links(HubApp.appContext, route.mediaType, route.id) }
                    }
                    // Look for it on the drive in the background; the page never waits for it.
                    findOnDrive(loaded, isTv)
                    // Start TV shows on season 1 (or the first listed if there's no season 1).
                    if (isTv) loaded.defaultSeason()?.let { selectSeason(it) }
                    DetailUiState.Success(loaded, route.mediaType, providers.await())
                }
            } catch (e: Exception) {
                DetailUiState.Error("${e::class.simpleName}: ${e.message}")
            }
        }
    }
}

private fun TmdbDetail.toSaved(mediaType: String) =
    SavedTitle(mediaType, id, displayTitle, posterPath, System.currentTimeMillis())

/** Season 1 if it exists, else the first real season, else Specials (season 0). */
private fun TmdbDetail.defaultSeason(): Int? {
    val numbers = seasons.map { it.seasonNumber }
    return when {
        1 in numbers -> 1
        else -> numbers.filter { it > 0 }.minOrNull() ?: numbers.firstOrNull()
    }
}
