package com.grant.freestreaminghub.ui

import androidx.compose.runtime.Composable
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.grant.freestreaminghub.ui.classics.ClassicDetailScreen
import com.grant.freestreaminghub.ui.classics.ClassicsScreen
import com.grant.freestreaminghub.ui.classics.PlayerScreen
import com.grant.freestreaminghub.data.TmdbItem
import com.grant.freestreaminghub.ui.browse.BrowseScreen
import com.grant.freestreaminghub.ui.detail.DetailScreen
import com.grant.freestreaminghub.ui.home.HomeScreen
import com.grant.freestreaminghub.ui.search.SearchScreen
import com.grant.freestreaminghub.ui.settings.SettingsScreen
import com.grant.freestreaminghub.ui.sports.LivePlayerScreen
import com.grant.freestreaminghub.ui.sports.MultiViewPlayerScreen
import com.grant.freestreaminghub.ui.sports.GameScreen
import com.grant.freestreaminghub.ui.sports.SportsScreen
import kotlinx.serialization.Serializable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut

// Type-safe routes: each screen's address is a @Serializable type,
// and its arguments are just constructor parameters.
@Serializable
object HomeRoute

@Serializable
object SearchRoute

@Serializable
object BrowseRoute

@Serializable
object SettingsRoute

@Serializable
object SportsRoute

@Serializable
object ClassicsRoute

/** A live stream from the Sports page's feed (looked up by id, so the stream URL stays out of the route). */
@Serializable
data class LiveStreamRoute(val eventId: String)

/** One game's page (situation, stats, Play). [league] is a League enum name; [id] is ESPN's event id. */
@Serializable
data class GameRoute(val league: String, val id: String)

/** Multi-View: 2–4 live streams from the feed at once. [eventIds] are comma-separated, in box order. */
@Serializable
data class MultiViewRoute(val eventIds: String)

@Serializable
/** [queue]: ids of the films to auto-play after this one, joined with "|". */
data class ClassicRoute(val id: String, val queue: String = "")

@Serializable
data class PlayerRoute(val id: String, val startMs: Long, val queue: String)

@Serializable
data class DetailRoute(val mediaType: String, val id: Int)

@Composable
fun AppNavigation() {
    // Remembers the back stack. The remote's Back button pops it automatically.
    val navController = rememberNavController()

    NavHost(
        navController = navController,
        startDestination = HomeRoute,
        enterTransition = { fadeIn(tween(260)) + scaleIn(tween(320), initialScale = 0.97f) },
        exitTransition = { fadeOut(tween(180)) },
        popEnterTransition = { fadeIn(tween(260)) + scaleIn(tween(320), initialScale = 1.03f) },
        popExitTransition = { fadeOut(tween(180)) + scaleOut(tween(220), targetScale = 0.97f) },
    ) {
        // Home and Search both open the same detail screen.
        val openDetail: (TmdbItem) -> Unit = { item ->
            navController.navigate(DetailRoute(item.mediaType ?: "movie", item.id))
        }

        composable<HomeRoute> {
            HomeScreen(
                onItemClick = openDetail,
                onSearchClick = { navController.navigate(SearchRoute) },
                onBrowseClick = { navController.navigate(BrowseRoute) },
                onSettingsClick = { navController.navigate(SettingsRoute) },
                onClassicsClick = { navController.navigate(ClassicsRoute) },
                onSportsClick = { navController.navigate(SportsRoute) },
                onClassicClick = { item, queue -> navController.navigate(ClassicRoute(item.id, queue)) },
                onGameClick = { navController.navigate(GameRoute(it.league.name, it.id)) },
            )
        }
        composable<SportsRoute> {
            SportsScreen(
                onGame = { navController.navigate(GameRoute(it.league.name, it.id)) },
                onPlayStream = { navController.navigate(LiveStreamRoute(it.id)) },
                onMultiView = { events -> navController.navigate(MultiViewRoute(events.joinToString(",") { it.id })) },
            )
        }
        composable<GameRoute> {
            GameScreen(onPlayStream = { navController.navigate(LiveStreamRoute(it.id)) })
        }
        composable<MultiViewRoute> { entry ->
            MultiViewPlayerScreen(entry.toRoute<MultiViewRoute>().eventIds, onExit = { navController.popBackStack() })
        }
        composable<LiveStreamRoute> { entry ->
            LivePlayerScreen(entry.toRoute<LiveStreamRoute>().eventId, onExit = { navController.popBackStack() })
        }
        composable<ClassicsRoute> {
            ClassicsScreen(onItemClick = { item, queue -> navController.navigate(ClassicRoute(item.id, queue)) })
        }
        composable<ClassicRoute> { entry ->
            val r = entry.toRoute<ClassicRoute>()
            ClassicDetailScreen(onPlay = { detail, startMs ->
                navController.navigate(PlayerRoute(detail.item.id, startMs, r.queue))
            })
        }
        composable<PlayerRoute> {
            PlayerScreen(onExit = { navController.popBackStack() })
        }
        composable<BrowseRoute> {
            BrowseScreen(onItemClick = openDetail)
        }
        composable<SettingsRoute> {
            SettingsScreen()
        }
        composable<SearchRoute> {
            SearchScreen(onItemClick = openDetail, onGameClick = { navController.navigate(GameRoute(it.league.name, it.id)) })
        }
        composable<DetailRoute> {
            DetailScreen(onItemClick = openDetail)
        }
    }
}
