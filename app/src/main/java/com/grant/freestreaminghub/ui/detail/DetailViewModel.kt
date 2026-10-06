package com.grant.freestreaminghub.ui.detail

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.grant.freestreaminghub.data.TmdbClient
import com.grant.freestreaminghub.data.TmdbDetail
import com.grant.freestreaminghub.data.WatchGroup
import com.grant.freestreaminghub.data.toGroups
import com.grant.freestreaminghub.ui.DetailRoute
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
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

/**
 * Navigation puts the route's arguments into SavedStateHandle;
 * toRoute() turns them back into a DetailRoute.
 */
class DetailViewModel(savedStateHandle: SavedStateHandle) : ViewModel() {
    private val route = savedStateHandle.toRoute<DetailRoute>()

    private val _state = MutableStateFlow<DetailUiState>(DetailUiState.Loading)
    val state: StateFlow<DetailUiState> = _state.asStateFlow()

    init {
        load()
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
                    DetailUiState.Success(detail.await(), route.mediaType, providers.await())
                }
            } catch (e: Exception) {
                DetailUiState.Error("${e::class.simpleName}: ${e.message}")
            }
        }
    }
}
