package com.grant.freestreaminghub.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Response of movie/{id}/watch/providers and tv/{id}/watch/providers.
 * `results` is keyed by country code ("US", "GB", ...). The data comes from JustWatch,
 * which must be credited wherever it's shown.
 */
@Serializable
data class WatchProvidersResponse(
    val id: Int,
    val results: Map<String, RegionProviders> = emptyMap(),
)

/** Every way to watch a title in one country, grouped the way TMDB groups them. */
@Serializable
data class RegionProviders(
    /** TMDB's "where to watch" web page for this title. */
    val link: String? = null,
    /** Included with a subscription (Netflix, Hulu, ...). */
    val flatrate: List<WatchProvider> = emptyList(),
    /** Free, no ads (e.g. Kanopy with a library card). */
    val free: List<WatchProvider> = emptyList(),
    /** Free with ads (Tubi, Pluto TV, ...). */
    val ads: List<WatchProvider> = emptyList(),
    val rent: List<WatchProvider> = emptyList(),
    val buy: List<WatchProvider> = emptyList(),
)

@Serializable
data class WatchProvider(
    @SerialName("provider_id") val id: Int,
    @SerialName("provider_name") val name: String,
    @SerialName("logo_path") val logoPath: String? = null,
    /** Lower = more prominent. TMDB's suggested sort order. */
    @SerialName("display_priority") val displayPriority: Int = Int.MAX_VALUE,
)

/** How a provider offers a title, from the viewer's point of view. */
enum class WatchOption(val label: String) {
    Free("Free"),
    FreeWithAds("Free with ads"),
    Subscription("Stream"),
    RentOrBuy("Rent or buy"),
}

/** One section of the "Where to watch" list, e.g. "Free with ads: Tubi, Pluto TV". */
data class WatchGroup(val option: WatchOption, val providers: List<WatchProvider>)

/**
 * Turns TMDB's lists into display sections, cheapest first. Rent and buy are merged
 * because they're nearly always the same stores, and empty sections are dropped.
 */
fun RegionProviders.toGroups(): List<WatchGroup> {
    fun List<WatchProvider>.sorted() = distinctBy { it.id }.sortedBy { it.displayPriority }
    return listOf(
        WatchGroup(WatchOption.Free, free.sorted()),
        WatchGroup(WatchOption.FreeWithAds, ads.sorted()),
        WatchGroup(WatchOption.Subscription, flatrate.sorted()),
        WatchGroup(WatchOption.RentOrBuy, (rent + buy).sorted()),
    ).filter { it.providers.isNotEmpty() }
}
