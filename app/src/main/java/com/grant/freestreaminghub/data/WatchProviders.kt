package com.grant.freestreaminghub.data

import kotlinx.coroutines.async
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

private val AD_TIER = Regex("(?i)\\s+(standard |basic |premium )?with ads$")
private val CHANNEL = Regex("(?i)\\s+(amazon channel|apple tv channel|roku premium channel)$")

/**
 * Which service a provider is, ignoring ad tiers and add-on channels, so "Amazon Prime Video",
 * "Amazon Prime Video with Ads" and "Amazon Video" (rent) are all Prime Video, and "Paramount+
 * Amazon Channel" is Paramount+. Used to show one line per service.
 */
fun serviceKey(p: WatchProvider): String {
    val base = p.name.replace(CHANNEL, "").replace(AD_TIER, "").trim()
    return StreamingApps.appFor(base)?.packageName ?: base.lowercase()
}

/** The name to show for a provider: its app's name ("Prime Video", "Netflix"), no ad-tier wording. */
val WatchProvider.serviceName: String
    get() {
        val base = name.replace(CHANNEL, "").replace(AD_TIER, "").trim()
        val app = StreamingApps.appFor(base)?.appName ?: base
        // An add-on channel plays inside another app: "Paramount+ via Prime Video".
        val host = if (CHANNEL.containsMatchIn(name)) StreamingApps.appFor(name)?.appName else null
        return if (host != null && host != app) "$app via $host" else app
    }

/** One way to watch a title, as listed on its page: who offers it, how, and whether it's yours. */
data class WatchChoice(val provider: WatchProvider, val option: WatchOption, val isMine: Boolean)

/**
 * Every way to watch, best first: included with your services, free, free with ads, rent or buy
 * (cheapest first when [priceOf] knows prices), then subscriptions you don't have. Before any
 * services are picked in Settings, subscriptions come ahead of paying to rent.
 * Rent/buy is dropped for a service that already includes the title for you, and each service
 * appears once (its best option).
 */
fun rankChoices(
    groups: List<WatchGroup>?,
    mine: List<MyService>,
    priceOf: (WatchProvider) -> Double? = { null },
): List<WatchChoice> {
    if (groups.isNullOrEmpty()) return emptyList()
    val all = groups.flatMap { g -> g.providers.map { WatchChoice(it, g.option, mine.covers(it)) } }
    val includedForMe = all.filter { it.isMine && it.option != WatchOption.RentOrBuy }.map { serviceKey(it.provider) }.toSet()
    fun rank(c: WatchChoice) = when (c.option) {
        WatchOption.Subscription -> if (c.isMine) 0 else if (mine.isEmpty()) 3 else 4
        WatchOption.Free -> 1
        WatchOption.FreeWithAds -> 2
        WatchOption.RentOrBuy -> if (mine.isEmpty()) 4 else 3
    }
    // sortedWith is stable, so TMDB's display order is kept among equals.
    return all
        .filterNot { it.option == WatchOption.RentOrBuy && serviceKey(it.provider) in includedForMe }
        .sortedWith(
            compareBy(
                { rank(it) },
                // The service's own app before the same service as an add-on channel in another app.
                { if (CHANNEL.containsMatchIn(it.provider.name)) 1 else 0 },
                { if (it.option == WatchOption.RentOrBuy) priceOf(it.provider) ?: Double.MAX_VALUE else 0.0 },
            ),
        )
        // One line per service: its best way (e.g. Prime Video, not also "Prime Video with Ads").
        .distinctBy { serviceKey(it.provider) }
}

/**
 * "Can I watch this?" for Home rows: true if a title is free (with or without ads) or included
 * with one of the viewer's services. Looks up TMDB's US providers once per title and remembers
 * the answer for the session, so rebuilding Home doesn't repeat the requests.
 */
object Access {
    private val cache = java.util.concurrent.ConcurrentHashMap<String, RegionProviders>()

    private suspend fun providers(item: TmdbItem): RegionProviders? {
        val key = "${item.mediaType}-${item.id}"
        cache[key]?.let { return it }
        val r = runCatching {
            val res = if (item.mediaType == "tv") TmdbClient.api.tvWatchProviders(item.id) else TmdbClient.api.movieWatchProviders(item.id)
            res.results["US"] ?: RegionProviders()
        }.getOrNull() ?: return null
        cache[key] = r
        return r
    }

    suspend fun canWatch(item: TmdbItem, mine: List<MyService>): Boolean {
        val p = providers(item) ?: return false
        return p.free.isNotEmpty() || p.ads.isNotEmpty() || p.flatrate.any { mine.covers(it) }
    }

    /** Keeps only the titles the viewer can watch, in order. Checks run in parallel. */
    suspend fun filter(items: List<TmdbItem>, mine: List<MyService>): List<TmdbItem> = kotlinx.coroutines.coroutineScope {
        items.map { async { it to canWatch(it, mine) } }.map { it.await() }.filter { it.second }.map { it.first }
    }
}

/** Match scores from the latest "Top picks", so a title's page can show "97% match". */
object MatchScores {
    val byKey = java.util.concurrent.ConcurrentHashMap<String, Int>()
}
