package com.grant.freestreaminghub.ui

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.runtime.Composable
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.grant.freestreaminghub.data.Game
import com.grant.freestreaminghub.data.LiveEvent
import com.grant.freestreaminghub.ui.sports.GameScreen
import com.grant.freestreaminghub.ui.sports.LivePlayerScreen
import com.grant.freestreaminghub.ui.sports.MainScreen
import com.grant.freestreaminghub.ui.sports.MultiViewPlayerScreen
import kotlinx.serialization.Serializable

// Type-safe routes: each screen's address is a @Serializable type,
// and its arguments are just constructor parameters.

/** The tabs (Today, Scores, Picks, Watch, Settings). */
@Serializable
object MainRoute

/** One game's page (situation, stats, lines, Watch). [league] is a League enum name; [id] is ESPN's event id. */
@Serializable
data class GameRoute(val league: String, val id: String)

/** A live stream from the feed (looked up by id, so the stream URL stays out of the route). */
@Serializable
data class LiveStreamRoute(val eventId: String)

/** Multi-View: 2–4 live streams from the feed at once. [eventIds] are comma-separated, in box order. */
@Serializable
data class MultiViewRoute(val eventIds: String)

@Composable
fun AppNavigation() {
    // Remembers the back stack. The remote's Back button pops it automatically.
    val navController = rememberNavController()
    val openGame: (Game) -> Unit = { navController.navigate(GameRoute(it.league.name, it.id)) }
    val playStream: (LiveEvent) -> Unit = { navController.navigate(LiveStreamRoute(it.id)) }

    NavHost(
        navController = navController,
        startDestination = MainRoute,
        enterTransition = { fadeIn(tween(260)) + scaleIn(tween(320), initialScale = 0.97f) },
        exitTransition = { fadeOut(tween(180)) },
        popEnterTransition = { fadeIn(tween(260)) + scaleIn(tween(320), initialScale = 1.03f) },
        popExitTransition = { fadeOut(tween(180)) + scaleOut(tween(220), targetScale = 0.97f) },
    ) {
        composable<MainRoute> {
            MainScreen(
                onGame = openGame,
                onPlayStream = playStream,
                onMultiView = { events -> navController.navigate(MultiViewRoute(events.joinToString(",") { it.id })) },
            )
        }
        composable<GameRoute> {
            GameScreen(onPlayStream = playStream)
        }
        composable<LiveStreamRoute> { entry ->
            LivePlayerScreen(entry.toRoute<LiveStreamRoute>().eventId, onExit = { navController.popBackStack() })
        }
        composable<MultiViewRoute> { entry ->
            MultiViewPlayerScreen(entry.toRoute<MultiViewRoute>().eventIds, onExit = { navController.popBackStack() })
        }
    }
}
