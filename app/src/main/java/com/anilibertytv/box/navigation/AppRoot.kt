package com.anilibertytv.box.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.anilibertytv.box.core.designsystem.AppColors
import com.anilibertytv.box.core.designsystem.AppDimens
import com.anilibertytv.box.feature.home.HomeScreen
import com.anilibertytv.box.feature.placeholder.PlaceholderScreen

/** Корень интерфейса: боковое меню поверх контента и граф навигации. */
@Composable
fun AppRoot() {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val selected = RailItem.entries.firstOrNull { item ->
        entry?.destination?.hierarchy?.any { it.hasRoute(item.route::class) } == true
    }

    AppScaffold(
        selected = selected,
        onSelect = { item ->
            nav.navigate(item.route) {
                popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
        },
    ) {
        NavHost(navController = nav, startDestination = HomeRoute, modifier = Modifier.fillMaxSize()) {
            composable<HomeRoute> { HomeScreen() }
            composable<SearchRoute> { PlaceholderScreen("Поиск", 3) }
            composable<CatalogRoute> { PlaceholderScreen("Каталог", 3) }
            composable<ScheduleRoute> { PlaceholderScreen("Расписание", 3) }
            composable<MyRoute> { PlaceholderScreen("Моё", 4) }
            composable<GenresRoute> { PlaceholderScreen("Жанры", 3) }
            composable<SettingsRoute> { PlaceholderScreen("Настройки", 5) }
        }
    }
}

/** Каркас экрана: контент правее свёрнутого меню, меню — поверх контента. */
@Composable
fun AppScaffold(
    selected: RailItem?,
    onSelect: (RailItem) -> Unit,
    forceExpanded: Boolean = false,
    content: @Composable () -> Unit,
) {
    Box(Modifier.fillMaxSize().background(AppColors.Bg)) {
        Box(Modifier.fillMaxSize().padding(start = AppDimens.RailCollapsed)) { content() }
        NavRail(selected = selected, onSelect = onSelect, forceExpanded = forceExpanded)
    }
}
