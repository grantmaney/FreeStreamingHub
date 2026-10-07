package com.grant.freestreaminghub.ui

import androidx.compose.runtime.Composable
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.grant.freestreaminghub.ui.classics.ClassicDetailScreen
import com.grant.freestreaminghub.ui.classics.ClassicsScreen
import com.grant.freestreaminghub.ui.classics.PlayerScreen
import com.grant.freestreaminghub.data.StreamSource
import com.grant.freestreaminghub.data.TmdbItem
import com.grant.freestreaminghub.ui.drive.DriveScreen
import com.grant.freestreaminghub.ui.browse.BrowseScreen
import com.grant.freestreaminghub.ui.detail.DetailScreen
import com.grant.freestreaminghub.ui.home.HomeScreen
import com.grant.freestreaminghub.ui.search.SearchScreen
import com.grant.freestreaminghub.ui.settings.SettingsScreen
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

@Serializable
/** [queue]: ids of the films to auto-play after this one, joined with "|". */
data class ClassicRoute(val id: String, val queue: String = "")

/**
 * [streamUrl]: when set, plays this stream (via MediaDataSources) instead of looking up classic [id].
 * [streamSource]: whose auth headers the stream gets.
 */
@Serializable
data class PlayerRoute(
    val id: String,
    val startMs: Long,
    val queue: String,
    val streamUrl: String? = null,
    val streamTitle: String? = null,
    val streamSource: StreamSource = StreamSource.MediaServer,
)

/** A folder on the WebDAV drive. [folderUrl] null = the drive's top folder (WEBDAV_SERVER_URL). */
@Serializable
data class DriveRoute(val folderUrl: String? = null)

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
        // A file on the WebDAV drive, in the app's player with the drive's auth headers.
        val playFromDrive: (String, String) -> Unit = { url, title ->
            navController.navigate(
                PlayerRoute(id = url, startMs = 0, queue = "", streamUrl = url, streamTitle = title, streamSource = StreamSource.WebDav),
            )
        }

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
                onDriveClick = { navController.navigate(DriveRoute()) },
                onClassicClick = { item, queue -> navController.navigate(ClassicRoute(item.id, queue)) },
            )
        }
        composable<DriveRoute> {
            DriveScreen(
                onOpenFolder = { folder -> navController.navigate(DriveRoute(folder.url)) },
                onPlay = { file -> playFromDrive(file.url, file.name.substringBeforeLast('.')) },
            )
        }
        composable<SportsRoute> {
            SportsScreen()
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
            SearchScreen(onItemClick = openDetail)
        }
        composable<DetailRoute> {
            DetailScreen(onItemClick = openDetail, onPlayFromDrive = { file, title -> playFromDrive(file.url, title) })
        }
    }
}
