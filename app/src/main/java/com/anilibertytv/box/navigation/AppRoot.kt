package com.anilibertytv.box.navigation

import androidx.activity.compose.LocalActivity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.anilibertytv.box.BuildConfig
import com.anilibertytv.box.core.designsystem.AppColors
import com.anilibertytv.box.core.designsystem.AppDimens
import com.anilibertytv.box.core.designsystem.LocalDpadHold
import com.anilibertytv.box.core.designsystem.dpadHold
import com.anilibertytv.box.core.designsystem.rememberDpadHoldState
import com.anilibertytv.box.core.update.UpdateState
import com.anilibertytv.box.core.update.hasNewVersion
import com.anilibertytv.box.feature.home.HomeScreen
import com.anilibertytv.box.feature.placeholder.PlaceholderScreen
import com.anilibertytv.box.feature.settings.SettingsScreen
import com.anilibertytv.box.feature.update.UpdateDialog
import com.anilibertytv.box.feature.update.UpdatePermissionScreen
import com.anilibertytv.box.feature.update.UpdateViewModel
import com.anilibertytv.box.feature.update.UpdatedToast

/** Корень интерфейса: боковое меню поверх контента, граф навигации и всё про обновление (§6.9). */
@Composable
fun AppRoot(updates: UpdateViewModel = hiltViewModel()) {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val selected = RailItem.entries.firstOrNull { item ->
        entry?.destination?.hierarchy?.any { it.hasRoute(item.route::class) } == true
    }
    val update by updates.state.collectAsStateWithLifecycle()
    val needsPermission by updates.needsPermission.collectAsStateWithLifecycle()
    val justUpdated by updates.justUpdatedTo.collectAsStateWithLifecycle()
    val m = updates.manager
    val activity = LocalActivity.current

    if (needsPermission) {
        // экран разрешения целиком вместо интерфейса: фокус не уйдёт в меню
        val version = (update as? UpdateState.Ready)?.info?.versionName
        UpdatePermissionScreen(
            versionName = version,
            onOpenSettings = { runCatching { activity?.startActivity(m.permissionIntent()) } },
            onNotNow = m::dismissPermission,
        )
        BackHandler(onBack = m::dismissPermission)
        return
    }

    Box(Modifier.fillMaxSize()) {
        AppScaffold(
            selected = selected,
            onSelect = { item ->
                nav.navigate(item.route) {
                    popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                    launchSingleTop = true
                    restoreState = true
                }
            },
            dotOn = if (update.hasNewVersion) RailItem.Settings else null,
        ) {
            NavHost(navController = nav, startDestination = HomeRoute, modifier = Modifier.fillMaxSize()) {
                composable<HomeRoute> { HomeScreen() }
                composable<SearchRoute> { PlaceholderScreen("Поиск", 3) }
                composable<CatalogRoute> { PlaceholderScreen("Каталог", 3) }
                composable<ScheduleRoute> { PlaceholderScreen("Расписание", 3) }
                composable<MyRoute> { PlaceholderScreen("Моё", 4) }
                composable<GenresRoute> { PlaceholderScreen("Жанры", 3) }
                composable<SettingsRoute> { SettingsScreen() }
            }
        }
        UpdatedToast(justUpdated, m::consumeJustUpdated, Modifier.align(Alignment.BottomEnd))
    }

    // окно «Доступно обновление»: один раз за запуск, только на главной, никогда в плеере
    var dialog by remember { mutableStateOf<UpdateState.Ready?>(null) }
    LaunchedEffect(update, selected) {
        val ready = update as? UpdateState.Ready
        if (ready != null && selected == RailItem.Home && dialog == null && m.shouldShowDialog()) dialog = ready
    }
    dialog?.let { d ->
        val later = { dialog = null; m.snooze(); Unit }
        Dialog(
            onDismissRequest = { if (d.mandatory) activity?.finish() else later() },
            properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
        ) {
            UpdateDialog(
                info = d.info,
                currentVersion = BuildConfig.VERSION_NAME,
                mandatory = d.mandatory,
                onInstall = { dialog = null; m.install() },
                onLater = later,
                onSkip = { dialog = null; m.skipCurrent() },
                onExit = { activity?.finish() },
            )
        }
    }
}

/** Каркас экрана: контент правее свёрнутого меню, меню — поверх контента. */
@Composable
fun AppScaffold(
    selected: RailItem?,
    onSelect: (RailItem) -> Unit,
    forceExpanded: Boolean = false,
    dotOn: RailItem? = null,
    content: @Composable () -> Unit,
) {
    val hold = rememberDpadHoldState()
    CompositionLocalProvider(LocalDpadHold provides hold) {
        Box(Modifier.fillMaxSize().background(AppColors.Bg).dpadHold(hold)) {
            Box(Modifier.fillMaxSize().padding(start = AppDimens.RailCollapsed)) { content() }
            NavRail(selected = selected, onSelect = onSelect, forceExpanded = forceExpanded, dotOn = dotOn)
        }
    }
}
