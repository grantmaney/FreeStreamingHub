package com.grant.freestreaminghub.ui

import androidx.compose.runtime.Composable
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.grant.freestreaminghub.data.TmdbItem
import com.grant.freestreaminghub.ui.browse.BrowseScreen
import com.grant.freestreaminghub.ui.detail.DetailScreen
import com.grant.freestreaminghub.ui.home.HomeScreen
import com.grant.freestreaminghub.ui.search.SearchScreen
import com.grant.freestreaminghub.ui.settings.SettingsScreen
import kotlinx.serialization.Serializable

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
data class DetailRoute(val mediaType: String, val id: Int)

@Composable
fun AppNavigation() {
    // Remembers the back stack. The remote's Back button pops it automatically.
    val navController = rememberNavController()

    NavHost(navController = navController, startDestination = HomeRoute) {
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
            )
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
            DetailScreen()
        }
    }
}
