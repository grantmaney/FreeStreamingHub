package com.grant.freestreaminghub.data

/** An installable TV app, e.g. ("com.netflix.ninja", "Netflix"). */
data class TvApp(val packageName: String, val appName: String)

/**
 * Maps TMDB provider names to the Android TV app that plays them.
 *
 * Why names instead of TMDB's numeric IDs: TMDB lists many variants of one service
 * ("Netflix", "Netflix basic with Ads", "Peacock Premium Plus", ...), and names catch them all.
 * Package names were checked against their Google Play pages (2026-10-05).
 */
object StreamingApps {

    private class App(val packageName: String, val appName: String, val matches: (String) -> Boolean)

    private fun has(vararg words: String): (String) -> Boolean = { name -> words.any { name.contains(it) } }

    // Order matters: the first match wins, so specific rules come before general ones.
    private val apps = listOf(
        // "X Amazon Channel", "X Roku Premium Channel", "X Apple TV Channel" are add-on
        // subscriptions that play inside Prime Video / The Roku Channel / Apple TV.
        App("com.amazon.amazonvideo.livingroom", "Prime Video", has("amazon channel")),
        App("com.roku.web.trc", "The Roku Channel", has("roku premium channel", "roku channel")),
        App("com.apple.atve.androidtv.appletv", "Apple TV", has("apple tv channel", "apple tv")),
        App("com.google.android.youtube.tvunplugged", "YouTube TV", has("youtube tv")),
        App("com.google.android.youtube.tv", "YouTube", has("youtube")),
        App("com.amazon.amazonvideo.livingroom", "Prime Video", has("amazon", "prime video", "freevee")),
        App("com.netflix.ninja", "Netflix", has("netflix")),
        App("com.disney.disneyplus", "Disney+", has("disney")),
        App("com.hulu.livingroomplus", "Hulu", has("hulu")),
        // "Max" alone (and "HBO Max"), but not "Cinemax".
        App("com.wbd.stream", "HBO Max") { it == "max" || it.startsWith("max ") || it.contains("hbo max") },
        App("com.peacocktv.peacockandroid", "Peacock", has("peacock")),
        App("com.cbs.ott", "Paramount+", has("paramount")),
        App("com.tubitv", "Tubi", has("tubi")),
        App("tv.pluto.android", "Pluto TV", has("pluto")),
        App("com.plexapp.android", "Plex", has("plex")),
        App("com.crunchyroll.crunchyroid", "Crunchyroll", has("crunchyroll")),
        App("com.kanopy", "Kanopy", has("kanopy")),
        App("com.hoopladigital.android", "hoopla", has("hoopla")),
        App("air.com.vudu.air.DownloaderTablet", "Fandango at Home", has("fandango", "vudu")),
        App("com.google.android.videos", "Google TV", has("google play movies", "google tv")),
        App("com.sling", "Sling TV", has("sling")),
        App("com.dramafever.shudder", "Shudder", has("shudder")),
        App("com.mubi", "MUBI", has("mubi")),
        App("com.pbs.video", "PBS", has("pbs")),
        App("com.bydeluxe.d3.android.program.starz", "STARZ", has("starz")),
        App("com.amcplus.amcfullepisodes", "AMC+", has("amc+", "amc plus")),
        App("com.discovery.discoveryplus.mobile", "discovery+", has("discovery+", "discovery plus")),
        App("com.univision.prendetv", "ViX", has("vix")),
        App("com.acorntv.androidtv", "Acorn TV", has("acorn")),
        App("com.xumo.xumo.tv", "Xumo Play", has("xumo")),
        App("com.espn.score_center", "ESPN", has("espn")),
        // Broadcast and cable network apps (checked on Google Play 2026-10-06).
        App("com.nbcuni.nbc.androidtv", "NBC", { it == "nbc" || it.startsWith("nbc ") }),
        App("com.cbs.app", "CBS", { it == "cbs" }),
        App("com.cw.fullepisodes.android", "The CW", has("the cw")),
        App("com.aetn.history.watch", "HISTORY", { it == "history" || it.startsWith("history ") }),
        App("com.aetn.aetv.watch", "A&E", has("a&e")),
        App("com.discovery.tlcgo", "TLC", { it == "tlc" || it.startsWith("tlc ") }),
        App("com.philo.philo.google", "Philo", has("philo")),
        App("com.fubo.firetv.screen", "Fubo", has("fubo")),
        App("com.britbox.us", "BritBox", has("britbox")),
        App("com.xfinity.cloudtvr", "Xfinity Stream", has("xfinity")),
        // League and sports-network apps (for the Sports page). Checked on Google Play 2026-10-06.
        App("com.bamnetworks.mobile.android.gameday.atbat", "MLB", has("mlb")),
        App("com.nbaimd.gametime.nba2011", "NBA", { it == "nba" || it.startsWith("nba league pass") || it == "nba app" }),
        App("com.nhl.gc1112.free", "NHL", { it == "nhl" || it.startsWith("nhl.tv") || it == "nhl app" }),
        App("com.gotv.nflgamecenter.us.lite", "NFL", { it == "nfl" || it.startsWith("nfl+") || it == "nfl app" }),
        App("com.foxsports.android", "FOX Sports", has("fox sports", "fox one")),
    )

    /** The Android TV app that plays a provider, or null if we don't know it. */
    fun appFor(providerName: String): TvApp? {
        val name = providerName.lowercase()
        return apps.firstOrNull { it.matches(name) }?.let { TvApp(it.packageName, it.appName) }
    }
}
