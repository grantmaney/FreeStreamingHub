package com.grant.freestreaminghub.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.grant.freestreaminghub.HubApp
import com.grant.freestreaminghub.data.MyService
import com.grant.freestreaminghub.data.PlaybackPrefs
import com.grant.freestreaminghub.data.StreamingApps
import com.grant.freestreaminghub.data.TmdbClient
import com.grant.freestreaminghub.data.WatchProvider
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** [installed]: the service's app is on this TV (a hint only; it can't tell if you're subscribed). */
data class ServiceChoice(val provider: WatchProvider, val selected: Boolean, val installed: Boolean = false)

sealed interface SettingsUiState {
    data object Loading : SettingsUiState
    data class Ready(val services: List<ServiceChoice>) : SettingsUiState
    data class Error(val message: String) : SettingsUiState
}

class SettingsViewModel : ViewModel() {
    private val settings = HubApp.settings
    private val catalog = MutableStateFlow<Result<List<WatchProvider>>?>(null)

    /** TMDB's service list, with a check next to the ones saved in settings. */
    val state: StateFlow<SettingsUiState> = combine(catalog, settings.myServices) { result, mine ->
        val ids = mine.map { it.id }.toSet()
        when {
            result == null -> SettingsUiState.Loading
            result.isFailure -> SettingsUiState.Error(result.exceptionOrNull()?.message ?: "Unknown error")
            else -> SettingsUiState.Ready(result.getOrThrow().map { ServiceChoice(it, it.id in ids, isInstalled(it)) })
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUiState.Loading)

    val playback: StateFlow<PlaybackPrefs> = settings.playback
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PlaybackPrefs())

    fun updatePlayback(change: (PlaybackPrefs) -> PlaybackPrefs) {
        viewModelScope.launch { settings.updatePlayback(change) }
    }

    init {
        loadCatalog()
    }

    fun loadCatalog() {
        catalog.value = null
        viewModelScope.launch {
            catalog.value = runCatching {
                coroutineScope {
                    val movies = async { TmdbClient.api.movieProviderList().results }
                    val tv = async { TmdbClient.api.tvProviderList().results }
                    (movies.await() + tv.await())
                        .distinctBy { it.id }
                        .filterNot { isVariant(it.name) || isStore(it.name) }
                        // Well-known US services first (in this order), then everything else by TMDB's priority.
                        .sortedWith(compareBy({ popularRank(it.name) }, { it.displayPriority }))
                        .take(MAX_SERVICES)
                }
            }
        }
    }

    /**
     * Selects every service whose app is installed on this TV. Android doesn't let one app see
     * whether you're signed in to another, so this is a starting point to adjust by hand.
     */
    fun detectInstalled() {
        val list = (state.value as? SettingsUiState.Ready)?.services ?: return
        viewModelScope.launch {
            list.filter { it.installed && !it.selected }.forEach {
                settings.setService(MyService(it.provider.id, it.provider.name, it.provider.logoPath), true)
            }
        }
    }

    private fun isInstalled(p: WatchProvider): Boolean {
        val pkg = StreamingApps.appFor(p.name)?.packageName ?: return false
        val pm = HubApp.appContext.packageManager
        return (pm.getLeanbackLaunchIntentForPackage(pkg) ?: pm.getLaunchIntentForPackage(pkg)) != null
    }

    fun toggle(provider: WatchProvider, selected: Boolean) {
        viewModelScope.launch {
            settings.setService(MyService(provider.id, provider.name, provider.logoPath), selected)
        }
    }

    private companion object {
        /** The services most US viewers have, in the order they're shown. Matched by name prefix. */
        val POPULAR = listOf(
            "netflix", "hulu", "amazon prime video", "disney plus", "max", "hbo max", "peacock",
            "paramount plus", "apple tv", "youtube tv", "youtube premium", "sling tv", "fubotv",
            "philo", "starz", "mgm plus", "amc plus", "britbox", "crunchyroll", "espn",
            "tubi", "pluto tv", "the roku channel", "plex", "kanopy", "hoopla", "pbs",
        )

        fun popularRank(name: String): Int {
            val n = name.lowercase().replace("+", " plus").replace("  ", " ").trim()
            val i = POPULAR.indexOfFirst { n == it || n.startsWith("$it ") }
            return if (i >= 0) i else POPULAR.size
        }

        /** Rent/buy storefronts, not subscriptions. They still appear on detail pages. */
        fun isStore(name: String): Boolean {
            val n = name.lowercase()
            return n == "apple tv store" || n == "amazon video" || n.startsWith("google play") ||
                n.startsWith("fandango") || n == "microsoft store" || n.startsWith("justwatch")
        }

        /** Enough to cover every service people actually subscribe to, without endless scrolling. */
        const val MAX_SERVICES = 60

        /** Add-ons and ad tiers of a main service ("Netflix basic with Ads", "Starz Amazon Channel"). */
        fun isVariant(name: String): Boolean {
            val n = name.lowercase()
            return n.contains("with ads") || n.contains("amazon channel") ||
                n.contains("roku premium channel") || n.contains("apple tv channel")
        }
    }
}
