package com.grant.freestreaminghub.ui.detail

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.grant.freestreaminghub.data.TmdbClient
import com.grant.freestreaminghub.data.TmdbDetail
import com.grant.freestreaminghub.ui.DetailRoute
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface DetailUiState {
    data object Loading : DetailUiState
    data class Success(val detail: TmdbDetail, val mediaType: String) : DetailUiState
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
                val detail = if (route.mediaType == "tv") {
                    TmdbClient.api.tvDetail(route.id)
                } else {
                    TmdbClient.api.movieDetail(route.id)
                }
                DetailUiState.Success(detail, route.mediaType)
            } catch (e: Exception) {
                DetailUiState.Error("${e::class.simpleName}: ${e.message}")
            }
        }
    }
}
