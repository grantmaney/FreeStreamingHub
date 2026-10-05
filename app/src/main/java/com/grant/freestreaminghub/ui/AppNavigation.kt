package com.grant.freestreaminghub.ui

import androidx.compose.runtime.Composable
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.grant.freestreaminghub.ui.detail.DetailScreen
import com.grant.freestreaminghub.ui.home.HomeScreen
import com.grant.freestreaminghub.ui.search.SearchScreen
import kotlinx.serialization.Serializable

// Type-safe routes: each screen's address is a @Serializable type,
// and its arguments are just constructor parameters.
@Serializable
object HomeRoute

@Serializable
object SearchRoute

@Serializable
data class DetailRoute(val mediaType: String, val id: Int)

@Composable
fun AppNavigation() {
    // Remembers the back stack. The remote's Back button pops it automatically.
    val navController = rememberNavController()

    NavHost(navController = navController, startDestination = HomeRoute) {
        composable<HomeRoute> {
            HomeScreen(
                onItemClick = { item ->
                    navController.navigate(DetailRoute(item.mediaType ?: "movie", item.id))
                },
                onSearchClick = { navController.navigate(SearchRoute) },
            )
        }
        composable<SearchRoute> {
            // Opening results arrives in Phase 2.7.
            SearchScreen(onItemClick = {})
        }
        composable<DetailRoute> {
            DetailScreen()
        }
    }
}
