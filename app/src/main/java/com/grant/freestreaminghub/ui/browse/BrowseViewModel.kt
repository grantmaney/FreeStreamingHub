package com.grant.freestreaminghub.ui.browse

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.grant.freestreaminghub.HubApp
import com.grant.freestreaminghub.data.Discover
import com.grant.freestreaminghub.data.DiscoverFilters
import com.grant.freestreaminghub.data.TmdbItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class BrowseUiState(
    val filters: DiscoverFilters = DiscoverFilters(),
    /** Limit results to the services picked in Settings. On by default once there are any. */
    val myServicesOnly: Boolean = false,
    val hasServices: Boolean = false,
    val items: List<TmdbItem> = emptyList(),
    val loading: Boolean = true,
    val hasMore: Boolean = false,
    val error: String? = null,
)

class BrowseViewModel : ViewModel() {
    private val _state = MutableStateFlow(BrowseUiState())
    val state: StateFlow<BrowseUiState> = _state.asStateFlow()

    private var myServiceIds: List<Int> = emptyList()
    private var page = 0
    private var job: Job? = null

    init {
        viewModelScope.launch {
            myServiceIds = HubApp.settings.myServices.first().map { it.id }
            val has = myServiceIds.isNotEmpty()
            _state.update { it.copy(hasServices = has, myServicesOnly = has) }
            reload()
        }
    }

    fun setFilters(filters: DiscoverFilters) {
        _state.update { it.copy(filters = filters) }
        reload()
    }

    fun setMyServicesOnly(on: Boolean) {
        _state.update { it.copy(myServicesOnly = on) }
        reload()
    }

    /** Called when the grid nears its end. Ignored while a page is already loading. */
    fun loadMore() {
        val s = _state.value
        if (s.loading || !s.hasMore) return
        fetch(reset = false)
    }

    private fun reload() = fetch(reset = true)

    private fun fetch(reset: Boolean) {
        job?.cancel() // A newer filter choice wins over an older, slower request.
        if (reset) {
            page = 0
            _state.update { it.copy(items = emptyList(), hasMore = false) }
        }
        _state.update { it.copy(loading = true, error = null) }
        job = viewModelScope.launch {
            val s = _state.value
            val filters = s.filters.copy(providerIds = if (s.myServicesOnly) myServiceIds else emptyList())
            try {
                val result = Discover.page(filters, page + 1)
                page++
                _state.update { st ->
                    st.copy(
                        items = (st.items + result.items).distinctBy { "${it.mediaType}-${it.id}" },
                        hasMore = result.hasMore,
                        loading = false,
                    )
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _state.update { it.copy(loading = false, error = "${e::class.simpleName}: ${e.message}") }
            }
        }
    }
}
