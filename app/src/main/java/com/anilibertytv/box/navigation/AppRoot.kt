package com.anilibertytv.box.navigation

import com.anilibertytv.box.feature.seasonal.rememberSeasonHost
import com.anilibertytv.box.feature.seasonal.SeasonQuestion
import com.anilibertytv.box.feature.seasonal.SeasonStage
import com.anilibertytv.box.feature.seasonal.SeasonLook
import com.anilibertytv.box.feature.seasonal.LocalSeason
import com.anilibertytv.box.core.designsystem.LocalCardDecor
import androidx.compose.animation.core.animateFloatAsState
import com.anilibertytv.box.feature.settings.SettingsSection
import com.anilibertytv.box.feature.download.DownloadsScreen
import com.anilibertytv.box.feature.download.DownloadDialogs
import com.anilibertytv.box.feature.download.DownloadNote
import com.anilibertytv.box.feature.download.LocalDownloads
import com.anilibertytv.box.feature.download.DownloadsViewModel
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.anilibertytv.box.core.datastore.ScreensaverStyle
import com.anilibertytv.box.feature.screensaver.SaverKey
import com.anilibertytv.box.feature.report.LocalReportProblem
import com.anilibertytv.box.feature.report.ReportDialog
import com.anilibertytv.box.feature.report.ReportViewModel
import com.anilibertytv.box.feature.screensaver.SaverState
import com.anilibertytv.box.feature.screensaver.SaverStyles
import com.anilibertytv.box.feature.screensaver.beside
import com.anilibertytv.box.feature.screensaver.needsFrames
import com.anilibertytv.box.feature.screensaver.Screensaver
import com.anilibertytv.box.feature.screensaver.ScreensaverViewModel
import com.anilibertytv.box.feature.screensaver.current
import com.anilibertytv.box.feature.screensaver.saverKey
import com.anilibertytv.shared.screensaver.SaverPlan
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import com.anilibertytv.box.core.designsystem.EdgeScroll
import com.anilibertytv.box.core.designsystem.AppIcons
import com.anilibertytv.box.feature.update.HintToast
import com.anilibertytv.box.feature.my.MyScreen
import com.anilibertytv.box.core.designsystem.AppDialog
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.EnterTransition
import com.anilibertytv.box.core.designsystem.Motion
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import com.anilibertytv.box.R
import androidx.compose.ui.res.stringResource
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.CompositionLocalProvider
import com.anilibertytv.box.core.designsystem.LibraryMarks
import com.anilibertytv.box.core.designsystem.LocalLibraryMarks
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.runtime.withFrameNanos
import androidx.navigation.NavController
import androidx.navigation.toRoute
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.unit.DpSize
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import com.anilibertytv.box.feature.splash.SplashOverlay
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.anilibertytv.box.BuildConfig
import com.anilibertytv.box.core.designsystem.AppColors
import com.anilibertytv.box.core.designsystem.AppDimens
import com.anilibertytv.box.core.designsystem.LocalDpadHold
import com.anilibertytv.box.core.designsystem.LocalOverscanPadding
import com.anilibertytv.box.feature.overscan.OverscanCalibration
import com.anilibertytv.box.feature.overscan.OverscanQuestion
import com.anilibertytv.box.core.designsystem.dpadHold
import com.anilibertytv.box.core.designsystem.rememberDpadHoldState
import com.anilibertytv.box.core.update.UpdateState
import com.anilibertytv.box.core.update.hasNewVersion
import com.anilibertytv.box.core.update.UpdateOffer
import com.anilibertytv.box.core.update.offer
import com.anilibertytv.box.feature.home.HomeScreen
import com.anilibertytv.box.feature.catalog.CatalogScreen
import com.anilibertytv.box.feature.search.SearchRequest
import com.anilibertytv.box.feature.search.SearchScreen
import com.anilibertytv.box.feature.episodes.EpisodesScreen
import com.anilibertytv.box.feature.genres.FranchiseScreen
import com.anilibertytv.box.feature.genres.GenreScreen
import com.anilibertytv.box.feature.genres.GenresScreen
import com.anilibertytv.box.feature.schedule.ScheduleScreen
import com.anilibertytv.box.feature.team.TeamScreen
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.type
import com.anilibertytv.box.feature.release.ReleaseScreen
import com.anilibertytv.box.feature.player.PlayerScreen
import com.anilibertytv.box.feature.login.LoginScreen
import com.anilibertytv.box.feature.profile.ProfileAvatar
import com.anilibertytv.box.feature.profile.ProfileScreen
import com.anilibertytv.box.core.account.Session
import com.anilibertytv.box.feature.settings.SettingsScreen
import com.anilibertytv.box.feature.update.UpdateDialog
import com.anilibertytv.box.feature.update.UpdatePermissionScreen
import com.anilibertytv.box.feature.update.UpdateViewModel
import com.anilibertytv.box.feature.update.UpdatedToast
import com.anilibertytv.shared.link.LinkTarget

/** Корень интерфейса: боковое меню поверх контента, граф навигации и всё про обновление (§6.9). */
@Composable
fun AppRoot(
    link: LinkTarget? = null,
    onLinkHandled: () -> Unit = {},
    splash: Boolean = false,
    updates: UpdateViewModel = hiltViewModel(),
    root: RootViewModel = hiltViewModel(),
    saverVm: ScreensaverViewModel = hiltViewModel(),
    reportVm: ReportViewModel = hiltViewModel(),
    downloadsVm: DownloadsViewModel = hiltViewModel(),
) {
    val nav = rememberNavController()
    // одна и та же функция на всё время: иначе смена значения перерисовала бы всё дерево
    val openReport = remember(reportVm) { { reportVm.open() } }
    val pageStart = remember { PageStart() }
    // запрос поиска снаружи (Assistant, кнопка поиска пульта) ждёт, пока экран поиска его заберёт
    var searchRequest by remember { mutableStateOf<SearchRequest?>(null) }
    val openSearch: (SearchRequest) -> Unit = { r ->
        searchRequest = r
        pageStart.request(RailItem.Search)
        nav.navigate(SearchRoute) {
            popUpTo(nav.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }
    // ссылка с главного экрана телевизора: пока её экран не нарисован, всё закрыто. Иначе на мгновение были видны
    // главная и боковое меню. По стеку навигации этого не узнать: при запуске с нуля плеер числился открытым раньше,
    // чем появлялся, — заставка сходила, и главная мелькала на кадр (0.9.8)
    val shown = remember { ShownScreen() }
    val linkCover by rememberLinkCover(link) { shown.awaitTop(nav) }
    // переход по ссылке с главного экрана ТВ: прежний экран (обычно главная с меню) уходит сразу,
    // без угасания — раньше он был виден на мгновение перед страницей аниме (#39)
    var linkNav by remember { mutableStateOf(false) }
    // ссылка на релиз или эпизод (§6.5): поверх главной, Назад возвращает на неё
    LaunchedEffect(link) {
        if (link != null) linkNav = true
        when (link) {
            is LinkTarget.Release -> nav.openLink(ReleaseRoute(link.alias))
            is LinkTarget.Player -> {
                val player = PlayerRoute(link.alias, link.episodeId, startSec = link.startSec, fromTvHome = link.fromTvHome)
                if (link.fromTvHome) nav.openCard(player) else nav.openLink(player)
            }
            is LinkTarget.Search -> {
                nav.closePlayer()
                openSearch(SearchRequest(link.query, link.voice))
            }
            null -> {
                // ссылку отметили обработанной (link = null — этот же эффект с новым ключом): переход
                // начинается в следующих кадрах, правило «без угасания» держим, пока он не начался
                if (linkNav) { delay(500); linkNav = false }
                return@LaunchedEffect
            }
        }
        onLinkHandled()
    }
    val entry by nav.currentBackStackEntryAsState()
    val topLevel = RailItem.entries.firstOrNull { item ->
        entry?.destination?.hierarchy?.any { it.hasRoute(item.route::class) } == true
    }
    // релиз и плеер открываются из раздела — метка в меню остаётся на нём
    var lastTop by rememberSaveable { mutableStateOf(RailItem.Home) }
    if (topLevel != null) lastTop = topLevel
    val selected = topLevel ?: lastTop
    val fullScreen = entry?.destination?.hasRoute(PlayerRoute::class) == true
    // вход — во весь экран без меню (макеты 22, 23), но с «Полями экрана»
    val loginScreen = entry?.destination?.hasRoute(LoginRoute::class) == true
    val calmScreen = entry?.destination?.let { d -> listOf(SettingsRoute::class, StorageSettingsRoute::class, ProfileRoute::class).any { d.hasRoute(it) } } == true
    val session by root.session.collectAsStateWithLifecycle()
    val user = session as? Session.User
    val favorites = root.favorites.collectAsStateWithLifecycle()
    val collections = root.collections.collectAsStateWithLifecycle()
    val marks = remember(favorites, collections) { LibraryMarks(favorites, collections) }
    var welcome by remember { mutableStateOf<String?>(null) }
    val overscan by root.overscan.collectAsStateWithLifecycle()
    val askOverscan by root.askOverscan.collectAsStateWithLifecycle()
    val askSeason by root.askSeason.collectAsStateWithLifecycle()
    var calibrating by rememberSaveable { mutableStateOf(false) }
    // заставка (§4.1): только при холодном запуске без ссылки; пульт на ней игнорируется, кроме Назад
    var splashing by rememberSaveable { mutableStateOf(splash && link == null) }
    var homeReady by remember { mutableStateOf(false) }
    // пока играет вступление заставки, главная не собирается (плавность на слабых приставках)
    var splashIntro by remember { mutableStateOf(splashing) }
    var railLogo by remember { mutableStateOf<Rect?>(null) }
    val update by updates.state.collectAsStateWithLifecycle()
    val needsPermission by updates.needsPermission.collectAsStateWithLifecycle()
    val justUpdated by updates.justUpdatedTo.collectAsStateWithLifecycle()
    val m = updates.manager
    val activity = LocalActivity.current

    // сезонное оформление (§16): что сейчас показывать — одно на всё приложение
    val ui by root.ui.collectAsStateWithLifecycle()
    val animations by root.animations.collectAsStateWithLifecycle()
    val season = rememberSeasonHost(ui.seasonal, ui.season, animations.choice, launched = false)
    // летящее — когда приложение запустилось: заставка ушла и первый экран успел показаться
    LaunchedEffect(splashing) { if (!splashing) { delay(SEASON_AFTER_MS); season.launched = true } }

    if (needsPermission) {
        // экран разрешения целиком вместо интерфейса: фокус не уйдёт в меню
        val version = (update as? UpdateState.Ready)?.info?.versionName
        CompositionLocalProvider(LocalSeason provides season) {
            SeasonStage(SeasonLook(), Modifier.fillMaxSize()) {
                UpdatePermissionScreen(
                    versionName = version,
                    onOpenSettings = { runCatching { activity?.startActivity(m.permissionIntent()) } },
                    onNotNow = m::dismissPermission,
                )
            }
        }
        BackHandler(onBack = m::dismissPermission)
        return
    }

    // заставка телевизора (макет 34): 5 мин без кнопок на любом экране, кроме плеера
    val saverStyle = ui.screensaver
    var saverOn by remember { mutableStateOf(false) }
    var swallowUp by remember { mutableStateOf(false) }
    val saverState = remember { SaverState() }
    // просмотр из настроек: какая заставка показана; null — включилась сама
    var saverPreview by remember { mutableStateOf<ScreensaverStyle?>(null) }
    val saverItems by saverVm.items.collectAsStateWithLifecycle()
    val keys = remember { MutableSharedFlow<Unit>(extraBufferCapacity = 1) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val idleWatch = saverStyle != ScreensaverStyle.Off && !fullScreen && !splashing && !calibrating
    val currentStyle by rememberUpdatedState(saverStyle)
    val openSaverPreview = {
        saverPreview = saverStyle.takeIf { it in SaverStyles } ?: SaverStyles.first()
        saverVm.load(frames = true)
        saverState.reset()
        saverOn = true
    }
    LaunchedEffect(idleWatch) {
        if (!idleWatch) {
            saverOn = false
            return@LaunchedEffect
        }
        // таймер начинается заново с каждой кнопкой (без опроса); в фоне заставку не включаем
        keys.onStart { emit(Unit) }.collectLatest {
            delay(SaverPlan.IDLE_MS)
            // уже открыта (просмотр из настроек) — остаётся, как есть
            if (!saverOn && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                saverPreview = null
                saverVm.load(currentStyle.needsFrames)
                saverState.reset()
                saverOn = true
            }
        }
    }
    LaunchedEffect(link) {
        if (link == null) return@LaunchedEffect
        saverOn = false
        // калибровка краёв осталась бы поверх серии
        if (calibrating) { root.cancelPreview(); calibrating = false }
    }

    Box(
        Modifier.fillMaxSize().onPreviewKeyEvent { e ->
            keys.tryEmit(Unit)
            when {
                // заставка: OK открывает показанное аниме, любая другая кнопка — выход туда, где были;
                // нажатие целиком (и отпускание) экрану под ней не достаётся
                saverOn -> {
                    val preview = saverPreview
                    val ok = e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter
                    if (e.type != KeyEventType.KeyDown) Unit
                    else if (preview != null && (e.key == Key.DirectionLeft || e.key == Key.DirectionRight)) {
                        if (e.nativeKeyEvent.repeatCount == 0) saverPreview = preview.beside(if (e.key == Key.DirectionLeft) -1 else 1)
                    } else if (preview != null) {
                        // удержанное OK, которым просмотр открыли, ничего не выбирает
                        if (e.nativeKeyEvent.repeatCount == 0) {
                            if (ok) root.setScreensaver(preview)
                            saverOn = false
                            swallowUp = true
                        }
                    } else {
                        val item = saverState.current(saverStyle, saverItems)
                        saverOn = false
                        swallowUp = true
                        if (saverKey(ok, saverState.shown ?: saverStyle) == SaverKey.Open && item != null) nav.navigate(ReleaseRoute(item.alias))
                    }
                    true
                }
                swallowUp && e.type == KeyEventType.KeyUp -> {
                    swallowUp = false
                    true
                }
                splashing -> e.key != Key.Back
                // кнопка поиска пульта: поиск и сразу голос (§3.6); в плеере не мешаем просмотру
                e.key == Key.Search && !fullScreen -> {
                    if (e.type == KeyEventType.KeyUp) openSearch(SearchRequest(voice = true))
                    true
                }
                else -> false
            }
        },
    ) {
      CompositionLocalProvider(LocalPageStart provides pageStart, LocalLibraryMarks provides marks, LocalReportProblem provides openReport, LocalDownloads provides downloadsVm, LocalSeason provides season, LocalCardDecor provides season.cards) {
        AppScaffold(
            selected = selected,
            onSelect = { item ->
                // экран вкладки сам поставит фокус на свой первый элемент (OnPageStart)
                pageStart.request(item)
                if (item == RailItem.Account && !session.isUser) {
                    nav.navigate(LoginRoute) { launchSingleTop = true }
                    return@AppScaffold
                }
                // тот же раздел, а открыт его вложенный экран (релиз из каталога): назад к началу
                // раздела. Раньше restoreState возвращал тот же релиз, и фокус падал на его эпизод
                if (topLevel == null && item == lastTop && runCatching { nav.popBackStack(item.route, inclusive = false) }.getOrDefault(false)) {
                    return@AppScaffold
                }
                nav.navigate(item.route) {
                    popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                    launchSingleTop = true
                    restoreState = true
                }
                // вкладка из меню — всегда её главный экран: restoreState возвращал весь стек раздела,
                // и «Поиск» открывался на аниме, открытом из поиска раньше. Сам главный экран
                // восстановлен как был (запрос и результаты поиска, фильтры каталога)
                runCatching { nav.popBackStack(item.route, inclusive = false) }
            },
            navKey = entry?.id,
            dotOn = if (update.hasNewVersion) RailItem.Settings else null,
            showRail = !fullScreen && !loginScreen,
            // в плеер меню уходит сразу: плеер в первые кадры чёрный, а меню гасло поверх него
            // серой полосой слева (#25) — на приставке, пока создаётся плеер, дольше 150 мс
            railFadesOut = !fullScreen,
            blackBackdrop = fullScreen,
            // место под меню у входа остаётся: экран входа сам заходит под него. Иначе в момент
            // перехода «В коллекцию» → вход уходящий релиз прыгал влево на ширину меню
            // место под меню и поля экрана остаются и у плеера: он сам растягивается до краёв
            // (fullBleed). Иначе в момент перехода релиз → плеер уходящий релиз «улетал» влево
            railSpace = true,
            edgeToEdge = false,
            account = RailAccount(
                signedIn = user != null,
                name = user?.profile?.displayName.orEmpty(),
                avatar = if (user != null) { size -> ProfileAvatar(user.profile, size) } else null,
            ),
            overscan = overscan.fraction,
            onLogoPlaced = { railLogo = it },
            // пока летит логотип заставки, настоящий значок скрыт — иначе видно два логотипа
            logoHidden = splashing,
            // вопрос о краях и калибровка — отдельные окна: после них фокус возвращается на экран.
            // Заставка тоже: пока она висит, фокус с экрана под ней мог пропасть (экран обновился),
            // и первая кнопка отдавала его меню — оно раскрывалось на секунду перед релизом
            overlayShown = askOverscan || calibrating || saverOn,
            // в плеере украшений нет, в настройках и профиле летящее едва заметно (§16)
            season = if (fullScreen) null else SeasonLook(calm = calmScreen, take = lastTop.ordinal),
            seasonCovered = splashing || saverOn,
        ) {
            CompositionLocalProvider(LocalShownScreen provides shown) { NavHost(
                navController = nav,
                startDestination = HomeRoute,
                modifier = Modifier.fillMaxSize(),
                // fade-through (§3.5): старый экран гаснет за 150 мс, новый проявляется за 250 мс
                // со scale 0.98 → 1. Стандартный crossfade 700 мс держал оба экрана на кадре — дёргалось
                // в плеер — без перехода, сразу чёрный кадр (#25): пока старый экран гас, а плеер
                // проявлялся, у левого края оставалась полоса — фон под меню рядом с плеером, а с
                // чёрным фоном — край гаснущей страницы (её область начинается правее меню)
                enterTransition = { if (targetState.destination.hasRoute(PlayerRoute::class)) EnterTransition.None else ScreenEnter },
                exitTransition = { if (linkNav || targetState.destination.hasRoute(PlayerRoute::class)) ExitTransition.None else ScreenExit },
                popEnterTransition = { ScreenPopEnter },
                popExitTransition = { ScreenPopExit },
            ) {
                screen<HomeRoute>(nav) {
                    HomeScreen(
                        onOpenRelease = { nav.navigate(ReleaseRoute(it)) },
                        onPlay = { nav.navigate(it) },
                        onLogin = { nav.navigate(LoginRoute) },
                        onExit = { activity?.finish() },
                        onReady = { homeReady = true },
                        holdContent = splashIntro,
                        splashing = splashing,
                        onOpenGenre = { g -> nav.navigate(GenreRoute(g.id, g.name)) },
                        onOpenFranchise = { nav.navigate(FranchiseRoute(it)) },
                        onDownloads = { nav.navigate(DownloadsRoute) },
                    )
                }
                screen<LoginRoute>(nav) {
                    Box(Modifier.fillMaxSize().underRail()) {
                        LoginScreen(
                            onDone = {
                                welcome = ""
                                nav.popBackStack()
                            },
                            onBack = { nav.popBackStack() },
                        )
                    }
                }
                screen<ProfileRoute>(nav) {
                    ProfileScreen(
                        onSignedOut = {
                            nav.navigate(HomeRoute) {
                                popUpTo(nav.graph.findStartDestination().id) { inclusive = false }
                                launchSingleTop = true
                            }
                        },
                    )
                }
                screen<ReleaseRoute>(nav) {
                    ReleaseScreen(
                        onPlay = { nav.navigate(it) },
                        onOpenRelease = { nav.navigate(ReleaseRoute(it)) },
                        onLogin = { nav.navigate(LoginRoute) },
                        onEpisodes = { nav.navigate(EpisodesRoute(it)) },
                        onFranchise = { nav.navigate(FranchiseRoute(it)) },
                        onTeam = { nav.navigate(TeamRoute) },
                    )
                }
                screen<TeamRoute>(nav) { TeamScreen() }
                screen<EpisodesRoute>(nav) { EpisodesScreen(onPlay = { nav.navigate(it) }) }
                screen<GenreRoute>(nav) { GenreScreen(onOpenRelease = { nav.navigate(ReleaseRoute(it)) }) }
                screen<FranchiseRoute>(nav) { FranchiseScreen(onOpenRelease = { nav.navigate(ReleaseRoute(it)) }) }
                screen<PlayerRoute>(nav) { entry ->
                    val fromTvHome = remember(entry) { entry.toRoute<PlayerRoute>().fromTvHome }
                    FullBleed { CompositionLocalProvider(LocalCardDecor provides null) {
                    PlayerScreen(
                        onBack = { if (!nav.popBackStack()) activity?.finish() },
                        onOpenRelease = { nav.leavePlayerTo(it) },
                        // «Смотреть дальше»: следующий сезон вместо этого плеера, Назад — туда же, откуда пришли
                        onPlayRelease = { alias ->
                            if (fromTvHome) nav.openCard(PlayerRoute(alias, fromTvHome = true))
                            else nav.navigate(PlayerRoute(alias)) { popUpTo<PlayerRoute> { inclusive = true } }
                        },
                    )
                    } }
                }
                screen<SearchRoute>(nav) {
                    SearchScreen(
                        onOpenRelease = { nav.navigate(ReleaseRoute(it)) },
                        request = searchRequest,
                        onRequestHandled = { searchRequest = null },
                    )
                }
                screen<CatalogRoute>(nav) { CatalogScreen(onOpenRelease = { nav.navigate(ReleaseRoute(it)) }) }
                screen<ScheduleRoute>(nav) { ScheduleScreen(onOpenRelease = { nav.navigate(ReleaseRoute(it)) }) }
                screen<MyRoute>(nav) {
                    MyScreen(
                        onOpenRelease = { nav.navigate(ReleaseRoute(it)) },
                        onPlay = { nav.navigate(it) },
                        onLogin = { nav.navigate(LoginRoute) { launchSingleTop = true } },
                    )
                }
                screen<GenresRoute>(nav) {
                    GenresScreen(
                        onOpenGenre = { g -> nav.navigate(GenreRoute(g.id, g.name)) },
                        onOpenFranchise = { nav.navigate(FranchiseRoute(it)) },
                    )
                }
                screen<SettingsRoute>(nav) { SettingsScreen(onOverscan = { calibrating = true }, onSaverPreview = openSaverPreview, onTeam = { nav.navigate(TeamRoute) }, onLogin = { nav.navigate(LoginRoute) }, onDownloads = { nav.navigate(DownloadsRoute) }) }
                screen<StorageSettingsRoute>(nav) {
                    SettingsScreen(
                        onOverscan = { calibrating = true }, onSaverPreview = openSaverPreview, onTeam = { nav.navigate(TeamRoute) }, onLogin = { nav.navigate(LoginRoute) },
                        onDownloads = { nav.navigate(DownloadsRoute) { launchSingleTop = true } }, section = SettingsSection.Storage,
                    )
                }
                screen<DownloadsRoute>(nav) {
                    DownloadsScreen(onPlay = { nav.navigate(it) }, onOpenRelease = { nav.navigate(ReleaseRoute(it)) }, onBack = { nav.popBackStack() })
                }
            } }
        }
      }
        UpdatedToast(justUpdated, m::consumeJustUpdated, Modifier.align(Alignment.BottomEnd))
        // «Вы вошли»: ник появляется, когда профиль загрузится
        val name = user?.profile?.displayName.orEmpty()
        HintToast(
            shown = welcome != null && !loginScreen,
            title = stringResource(R.string.login_welcome_title),
            text = if (name.isNotEmpty()) stringResource(R.string.login_welcome_named, name) else stringResource(R.string.login_welcome_text),
            icon = AppIcons.Check,
            tint = AppColors.Success,
            onDone = { welcome = null },
            modifier = Modifier.align(Alignment.BottomEnd),
        )
        // сервер закрыл сессию (выход на сайте, «Закрыть все сессии»)
        var expired by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { root.expired.collect { expired = true } }
        HintToast(
            shown = expired && !fullScreen,
            title = stringResource(R.string.login_expired_title),
            text = stringResource(R.string.login_expired_text),
            icon = AppIcons.Info,
            tint = AppColors.Warning,
            onDone = { expired = false },
            modifier = Modifier.align(Alignment.BottomEnd),
        )
        // ♥, коллекция или оценка не сохранились — значок уже вернулся назад
        var saveFailed by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { root.saveFailed.collect { saveFailed = true } }
        HintToast(
            shown = saveFailed && !fullScreen,
            title = stringResource(R.string.account_save_failed_title),
            text = stringResource(R.string.account_save_failed_text),
            icon = AppIcons.Alert,
            tint = AppColors.Warning,
            onDone = { saveFailed = false },
            modifier = Modifier.align(Alignment.BottomEnd),
        )
        // серию поставили на загрузку или она скачана (§5.6); в плеере это видно в «Эпизодах»
        var downloadNote by remember { mutableStateOf<DownloadNote?>(null) }
        var downloadNoteOn by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { downloadsVm.notes.collect { downloadNote = it; downloadNoteOn = true } }
        val note = downloadNote
        HintToast(
            shown = downloadNoteOn && !fullScreen,
            title = when (note) {
                is DownloadNote.Started -> stringResource(R.string.download_started, note.number, note.quality.label)
                is DownloadNote.Kept -> stringResource(R.string.download_kept, note.number)
                is DownloadNote.Finished -> stringResource(R.string.download_finished, note.number)
                null -> ""
            },
            text = when (note) {
                is DownloadNote.Finished -> note.name
                is DownloadNote.Kept -> stringResource(R.string.download_kept_text)
                is DownloadNote.Started -> stringResource(if (note.own) R.string.download_started_own else R.string.download_started_text)
                null -> ""
            },
            icon = if (note is DownloadNote.Started) AppIcons.Download else AppIcons.Check,
            tint = if (note is DownloadNote.Started) AppColors.Info else AppColors.Success,
            onDone = { downloadNoteOn = false },
            modifier = Modifier.align(Alignment.BottomEnd),
        )
        // «Анимации: Авто» стали «Упрощёнными»: приставка не успевала (§3.5 п.10)
        val slowNotice by root.slowNotice.collectAsStateWithLifecycle()
        HintToast(
            // в плеере не всплывает: замедление чаще всего замечаем именно там, а подсказка закрывала кадр
            shown = slowNotice && justUpdated == null && !fullScreen,
            title = stringResource(R.string.anim_slow_title),
            text = stringResource(R.string.anim_slow_text),
            icon = AppIcons.Info,
            tint = AppColors.Info,
            onDone = root::consumeSlowNotice,
            modifier = Modifier.align(Alignment.BottomEnd),
        )
        AnimatedVisibility(saverOn, enter = fadeIn(tween(600)), exit = fadeOut(tween(250))) {
            CompositionLocalProvider(LocalSeason provides season) {
                Screensaver(
                    saverPreview ?: saverStyle, saverItems, state = saverState,
                    hint = saverPreview?.let { stringResource(R.string.saver_hint_preview, stringResource(it.label)) },
                )
            }
        }
        if (splashing) {
            CompositionLocalProvider(LocalSeason provides season) {
                SplashOverlay(ready = homeReady, target = railLogo, onFinished = { splashing = false }, onIntroDone = { splashIntro = false })
            }
            BackHandler { activity?.finish() }
        }
        // заставка по ссылке — с первого же кадра: приложение возвращается из фона с прежним экраном
        // (главная, меню), а переход по ссылке начинается только после этого кадра. Раньше заставку
        // ставили в LaunchedEffect — на кадр позже, и главная с меню мелькали (#39). Плеер — чёрная,
        // страница аниме — цвета фона: она дальше проявляется так же, как при обычном переходе
        (link ?: linkCover)?.let { Box(Modifier.fillMaxSize().background(if (it is LinkTarget.Player) Color.Black else AppColors.Bg)) }
    }

    DownloadDialogs(downloadsVm, onDownloads = { nav.navigate(DownloadsRoute) { launchSingleTop = true } }, onSettings = { nav.navigate(StorageSettingsRoute) { launchSingleTop = true } })

    // отчёт о проблеме (§6.8); после падения спрашиваем, когда заставка ушла и плеер не открыт
    val reportStep by reportVm.step.collectAsStateWithLifecycle()
    LaunchedEffect(splashing, fullScreen, calibrating) {
        if (!splashing && !fullScreen && !calibrating) reportVm.checkCrash()
    }
    reportStep?.let { ReportDialog(it, onSend = reportVm::send, onDismiss = reportVm::dismiss, describe = reportVm) }

    // окно «Доступно обновление»: один раз за запуск, на любом экране, кроме плеера и заставки.
    // Раньше — только на главной: открыв аниме с главного экрана ТВ, на «Главную» часто не заходят,
    // и окно не появлялось вовсе
    var dialog by remember { mutableStateOf<UpdateOffer?>(null) }
    // плеер открывается и с вкладки «Главная» (карточка на главном экране ТВ): без !fullScreen окно
    // всплывало поверх серии, как только проверка обновления заканчивалась
    LaunchedEffect(update, selected, splashing, reportStep, fullScreen) {
        val ready = update.offer
        if (ready != null && !splashing && !fullScreen && reportStep == null && dialog == null && m.shouldShowDialog()) dialog = ready
    }
    // окно открыто, а серию включили с карточки на главном экране ТВ: оно ждёт выхода из плеера
    dialog?.takeIf { !fullScreen }?.let { d ->
        val later = { dialog = null; m.snooze(); Unit }
        AppDialog(onDismissRequest = { if (d.mandatory) activity?.finish() else later() }) {
            UpdateDialog(
                info = d.info,
                currentVersion = BuildConfig.VERSION_NAME,
                mandatory = d.mandatory,
                downloaded = update is UpdateState.Ready,
                onInstall = { dialog = null; m.installOrDownload() },
                onLater = later,
                onSkip = { dialog = null; m.skipCurrent() },
                onExit = { activity?.finish() },
            )
        }
    }

    // первый запуск: вопрос о краях экрана (§3.8). Окно обновления важнее — тогда спросим в следующий раз
    if (askOverscan && !splashing && dialog == null && reportStep == null && !fullScreen && !calibrating && topLevel == RailItem.Home) {
        OverscanQuestion(
            onAllVisible = root::answerOverscan,
            onCropped = { root.answerOverscan(); calibrating = true },
        )
    }
    // следом — про сезонное оформление; тем, кто обновился до 1.0, — только это окно. Уже выключили сами
    // в настройках — не спрашиваем
    if (askSeason && ui.seasonal && !askOverscan && !splashing && dialog == null && reportStep == null && !fullScreen && !calibrating && topLevel == RailItem.Home) {
        SeasonQuestion(still = season.still, onKeep = { root.answerSeason(true) }, onTurnOff = { root.answerSeason(false) })
    }
    if (calibrating) {
        val saved by root.saved.collectAsStateWithLifecycle()
        OverscanCalibration(
            current = saved,
            onPreview = root::preview,
            onSave = { root.save(it); calibrating = false },
            onCancel = { root.cancelPreview(); calibrating = false },
        )
    }
}

/**
 * Экран по ссылке снаружи. Плеер, оставленный кнопкой Home, при этом закрывается. Раньше он оставался
 * под новым: серию досматривали с карточки главного экрана ТВ, по «Назад» прежний плеер на мгновение
 * просыпался на старом месте и записывал его — прогресс откатывался на то, где нажали Home.
 */
internal fun NavController.openLink(route: Any) = navigate(route) { popUpTo<PlayerRoute> { inclusive = true } }

/**
 * Серия с карточки «Продолжить просмотр» главного экрана ТВ. Под плеером — страница этого аниме, под ней
 * главная: «Назад» ведёт по ним, а не сразу на главный экран телевизора. Что было открыто раньше, закрываем.
 */
internal fun NavController.openCard(player: PlayerRoute) {
    navigate(ReleaseRoute(player.release)) { popUpTo(graph.findStartDestination().id) }
    navigate(player)
}

/** Из плеера на страницу аниме. Если она и так под плеером — возвращаемся на неё, а не открываем вторую. */
internal fun NavController.leavePlayerTo(alias: String) {
    val under = previousBackStackEntry?.takeIf { it.destination.hasRoute(ReleaseRoute::class) }?.toRoute<ReleaseRoute>()
    if (under?.idOrAlias == alias) popBackStack()
    else navigate(ReleaseRoute(alias)) { popUpTo<PlayerRoute> { inclusive = true } }
}

/** То же для поиска: его вкладка открывается поверх сохранённого стека, и плеер остался бы в нём. */
internal fun NavController.closePlayer() { popBackStack<PlayerRoute>(inclusive = true) }

/** Через столько после заставки начинает лететь снег: первым рядам главной ещё нужны картинки. */
private const val SEASON_AFTER_MS = 1_000L

/** Сколько ждём, пока новый экран сможет взять фокус после выбора вкладки: дольше — нет сети, решает зритель. */
private const val FocusFallbackMs = 10_000L

/** Каркас экрана: контент правее свёрнутого меню, меню — поверх контента. */
@Composable
fun AppScaffold(
    selected: RailItem?,
    onSelect: (RailItem) -> Unit,
    forceExpanded: Boolean = false,
    dotOn: RailItem? = null,
    showRail: Boolean = true,
    railSpace: Boolean = showRail,
    overscan: Float = 0f,
    onLogoPlaced: (Rect) -> Unit = {},
    logoHidden: Boolean = false,
    account: RailAccount = RailAccount(signedIn = false),
    edgeToEdge: Boolean = !showRail,
    navKey: Any? = null,
    overlayShown: Boolean = false,
    railFadesOut: Boolean = true,
    /** Под экранами чёрный, а не фон приложения: открыт плеер (#25). */
    blackBackdrop: Boolean = false,
    /** Сезонное оформление этого экрана (§16); null — его нет. */
    season: SeasonLook? = null,
    seasonCovered: Boolean = false,
    content: @Composable () -> Unit,
) {
    val hold = rememberDpadHoldState()
    val contentFocus = remember { FocusRequester() }
    val view = LocalView.current
    val menuReturn = remember(view) { MenuReturn { (view as? RootForTest)?.semanticsOwner?.unmergedRootSemanticsNode } }
    var railFocused by remember { mutableStateOf(false) }
    var contentFocused by remember { mutableStateOf(false) }
    // Переход между экранами (не из меню): старый экран уходит вместе с фокусом, и Android отдаёт
    // фокус первому, что найдёт слева, — меню. Оно раскрывалось на долю секунды («Мне повезёт»,
    // клавиатура поиска) или так и оставалось с фокусом (Назад из «Команды»). Пока новый экран
    // не взял фокус, меню фокус не принимает. Раньше замок держался 1,5 с, а релиз на приставке
    // грузится дольше: меню раскрывалось и сворачивалось, когда экран загрузился. Теперь замок —
    // пока экран не возьмёт фокус; раньше его снимает только ← (зритель сам идёт в меню) или 15 с
    var railLocked by remember { mutableStateOf(false) }
    var lastKey by remember { mutableStateOf(navKey) }
    LaunchedEffect(navKey) {
        if (navKey == lastKey) return@LaunchedEffect
        lastKey = navKey
        if (railFocused) return@LaunchedEffect // выбрали пункт меню: дальше решает select()
        railLocked = true
        withTimeoutOrNull(15_000) {
            // старый экран, пока гаснет, ещё держит фокус — это не «новый экран взял фокус».
            // Ждём, пока он его отпустит; не отпустил за 1 с — фокус перешёл сразу на новый
            val dropped = withTimeoutOrNull(1_000) { snapshotFlow { contentFocused }.first { !it } } != null
            // экран загрузился, а фокус не взял или тут же потерял: раньше его не было до конца замка, 15 с.
            // Раз в 2 с ставим сами; пока страница грузится, вставать не на что, а уходящая фокус не берёт
            if (dropped) while (withTimeoutOrNull(2_000) { snapshotFlow { contentFocused || !railLocked }.first { it } } == null) runCatching { contentFocus.requestFocus() }
        }
        railLocked = false
        if (!contentFocused && !railFocused) runCatching { contentFocus.requestFocus() }
    }
    // Окно поверх приложения (вопрос о краях экрана при первом запуске, калибровка). Главная под
    // ним ещё ни разу не получала фокус; когда окно закрывается, Compose сам раздаёт фокус первому,
    // что найдёт, — меню (оно раскрывалось). Поэтому, пока окно открыто и пока экран не взял фокус
    // после него, меню фокус не принимает (тот же замок, что при переходах), а фокус — экрану
    var overlayLock by remember { mutableStateOf(overlayShown) }
    val windowInfo = LocalWindowInfo.current
    LaunchedEffect(overlayShown) {
        if (overlayShown) { overlayLock = true; return@LaunchedEffect }
        if (!overlayLock) return@LaunchedEffect
        withTimeoutOrNull(1_000) { snapshotFlow { windowInfo.isWindowFocused }.first { it } }
        withFrameNanos { }
        if (!contentFocused) runCatching { contentFocus.requestFocus() }
        withTimeoutOrNull(1_500) { snapshotFlow { contentFocused }.first { it } }
        overlayLock = false
    }
    // Возвращение в приложение (аниме выбрали на главном экране телевизора): окно снова получает
    // фокус, и пока ссылка не открыла релиз, Android мог отдать фокус меню — оно мелькало,
    // раскрываясь на мгновение. Пока окно без фокуса и сразу после возвращения меню фокус не
    // принимает, пока экран не возьмёт фокус (не дольше 1,5 с). Если уходили из меню — не трогаем
    val windowFocused = windowInfo.isWindowFocused
    var windowLock by remember { mutableStateOf(false) }
    LaunchedEffect(windowFocused) {
        if (!windowFocused) {
            windowLock = !railFocused
            return@LaunchedEffect
        }
        if (!windowLock) return@LaunchedEffect
        withFrameNanos { }
        if (!contentFocused && !railFocused) runCatching { contentFocus.requestFocus() }
        withTimeoutOrNull(1_500) { snapshotFlow { contentFocused }.first { it } }
        windowLock = false
    }
    // Новое окно (#38): после «Выйти» процесс живёт, и аниме с главного экрана ТВ открывает новое
    // окно — сначала «Главная», затем по ссылке релиз. Пока экран ещё ни разу не взял фокус, Android
    // отдавал его меню — оно раскрывалось на мгновение. Пока экран не возьмёт фокус впервые (не
    // дольше 3 с), меню фокус не принимает; ← снимает замок сразу
    var startLock by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        withTimeoutOrNull(3_000) { snapshotFlow { contentFocused || !startLock }.first { it } }
        startLock = false
        if (!contentFocused && !railFocused) runCatching { contentFocus.requestFocus() }
    }
    // после выбора вкладки зритель нажал что-то ещё: дальше фокус ведёт он сам
    val touched = remember { booleanArrayOf(false) }
    val hadFocus = remember { booleanArrayOf(false) }
    val fallback = remember { arrayOfNulls<Job>(1) }
    val scope = rememberCoroutineScope()
    /** Ставит фокус на экран, пока он там не удержится секунду или пока зритель не нажмёт кнопку. */
    suspend fun settle() {
        withTimeoutOrNull(FocusFallbackMs) {
            var held = 0
            while (!touched[0] && held < 4) {
                if (contentFocused) held++ else { held = 0; runCatching { contentFocus.requestFocus() } }
                delay(250)
            }
        }
    }
    // нажата ← — только так зритель попадает в меню с экрана. Всё остальное, что отдаёт меню фокус, —
    // выбор Android: кнопка в фокусе исчезла («Повторить», когда вернулась сеть, — проверка по
    // отчётам, 47.9b; «Сбросить фильтры» — 43.5), и он брал первое, что найдёт слева, — меню раскрывалось
    var leftHeld by remember { mutableStateOf(false) }
    val select: (RailItem) -> Unit = { item ->
        touched[0] = false
        menuReturn.forget()
        onSelect(item)
        // запасной путь: если экран не забрал фокус сам (§4.2), уводим его из меню на первый элемент
        // справа — после смены экрана, чтобы не попасть в уходящий. Одной попытки мало: сразу после
        // запуска «Каталог» строится дольше, фокусу некуда встать, и меню так и оставалось раскрытым
        // (проверка по отчётам, 41.1). Повторяем, пока фокус не удержится на экране, и прекращаем
        // с первой же кнопкой: ← в меню — решение зрителя
        fallback[0]?.cancel()
        fallback[0] = scope.launch {
            delay(Motion.ScreenFallbackMs)
            settle()
        }
    }
    // То, что было в фокусе, исчезло. Экран мог сам поставить фокус на соседний элемент; не поставил —
    // ставим на первый. При переходах и окнах поверх это делают их замки выше
    SideEffect { hold.focused = contentFocused || railFocused }
    LaunchedEffect(railFocused) { if (railFocused) menuReturn.find() }
    LaunchedEffect(contentFocused, railFocused) {
        if (contentFocused) hadFocus[0] = true
        // без меню (плеер, вход) фокус ведёт сам экран
        if (contentFocused || railFocused || !hadFocus[0] || !showRail) return@LaunchedEffect
        touched[0] = false
        repeat(2) { withFrameNanos { } }
        if (!railLocked && !overlayLock && !windowLock && !startLock) settle()
    }
    // под плеером чёрный: пока приставка создаёт плеер, переход стоит на месте, и на месте меню
    // была видна полоса фона приложения (#0E0E0E) рядом с чёрным плеером — «серая полоса» (#25)
    BoxWithConstraints(Modifier.fillMaxSize().background(if (blackBackdrop) Color.Black else AppColors.Bg)) {
        // «Поля экрана» (§3.7 п.7): обычные экраны целиком отодвигаются от краёв,
        // полноэкранные (плеер) рисуют кадр до краёв и сдвигают только свой оверлей
        val os = DpSize(maxWidth * overscan, maxHeight * overscan)
        val pad = if (!edgeToEdge) os else DpSize(0.dp, 0.dp)
        val bleed = ScreenBleed(start = pad.width + if (railSpace) AppDimens.RailCollapsed else 0.dp, end = pad.width, vertical = pad.height, overscan = os)
        CompositionLocalProvider(LocalDpadHold provides hold, LocalOverscanPadding provides (if (!edgeToEdge) DpSize(0.dp, 0.dp) else os), LocalScreenBleed provides bleed) {
            val railOpen = animateFloatAsState(if (showRail && (railFocused || forceExpanded)) 1f else 0f, tween(Motion.Short, easing = Motion.Standard), label = "railOpen")
            SeasonStage(
                look = season?.copy(hat = showRail),
                covered = seasonCovered,
                railOpen = remember(railOpen) { { railOpen.value } },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = pad.width, vertical = pad.height)
                    .dpadHold(hold)
                    .onPreviewKeyEvent {
                        if (it.type == KeyEventType.KeyDown) touched[0] = true
                        leftHeld = it.type == KeyEventType.KeyDown && it.key == Key.DirectionLeft
                        // экран ещё без фокуса, а зритель жмёт ←: пускаем в меню
                        if (!contentFocused && it.type == KeyEventType.KeyDown && it.key == Key.DirectionLeft) { railLocked = false; startLock = false }
                        if (it.type == KeyEventType.KeyDown && contentFocused) menuReturn.note()
                        // → из меню: туда, откуда ушли; этого места нет — на начало страницы, а не на то,
                        // что оказалось на высоте пункта меню. Странице нечего дать — как решит Android
                        it.type == KeyEventType.KeyDown && it.key == Key.DirectionRight && railFocused &&
                            (menuReturn.back() || runCatching { contentFocus.requestFocus(FocusDirection.Enter) }.getOrDefault(false))
                    },
            ) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .padding(start = if (railSpace) AppDimens.RailCollapsed else 0.dp)
                        .onFocusChanged { contentFocused = it.hasFocus }
                        .menuReturn(menuReturn)
                        .focusRequester(contentFocus),
                ) {
                    // прокрутка к фокусу «по краю» для всех списков. Системное правило Android TV ставит
                    // элемент в фокусе на 30 % высоты: список серий подъезжал снизу, сетки дёргались.
                    // Ряды с пивотом (PivotRow) и экраны с ручной прокруткой задают своё правило внутри
                    EdgeScroll(top = 12.dp, bottom = 12.dp) { content() }
                }
                // меню гаснет вместе с уходящим экраном, а не пропадает рывком
                AnimatedVisibility(showRail, enter = fadeIn(tween(Motion.Medium)), exit = if (railFadesOut) fadeOut(tween(Motion.Short)) else ExitTransition.None) {
                    NavRail(selected = selected, onSelect = select, modifier = Modifier.onFocusChanged { railFocused = it.hasFocus }, forceExpanded = forceExpanded, dotOn = dotOn, onLogoPlaced = onLogoPlaced, logoHidden = logoHidden, account = account, focusable = showRail && !railLocked && !overlayLock && !windowLock && !startLock, takesFocus = { leftHeld || railFocused })
                }
            }
        }
    }
}

/** Сколько места вокруг экрана занимают меню и «Поля экрана» (§3.7 п.7). */
@Immutable
internal data class ScreenBleed(val start: Dp = 0.dp, val end: Dp = 0.dp, val vertical: Dp = 0.dp, val overscan: DpSize = DpSize(0.dp, 0.dp))

internal val LocalScreenBleed = staticCompositionLocalOf { ScreenBleed() }

/**
 * Полноэкранный экран (плеер): кадр до краёв, под меню и поля экрана; поля получает только его
 * оверлей ([LocalOverscanPadding]). Отступы у области экранов при этом не меняются, поэтому
 * уходящий экран не сдвигается в момент перехода.
 */
@Composable
internal fun FullBleed(content: @Composable () -> Unit) {
    val b = LocalScreenBleed.current
    CompositionLocalProvider(LocalOverscanPadding provides b.overscan) {
        Box(
            Modifier.fillMaxSize().layout { m, c ->
                val l = b.start.roundToPx()
                val r = b.end.roundToPx()
                val v = b.vertical.roundToPx()
                val p = m.measure(Constraints.fixed(c.maxWidth + l + r, c.maxHeight + 2 * v))
                layout(c.maxWidth, c.maxHeight) { p.place(-l, -v) }
            },
        ) { content() }
    }
}

/** Экран без меню на месте, где меню оставлено: растягивается влево под него. */
private fun Modifier.underRail(): Modifier = layout { m, c ->
    val extra = AppDimens.RailCollapsed.roundToPx()
    val p = m.measure(c.copy(minWidth = c.minWidth + extra, maxWidth = c.maxWidth + extra))
    layout(c.maxWidth, p.height) { p.place(-extra, 0) }
}

private val ScreenEnter: EnterTransition =
    // только проявление: с увеличением от 0,98 экран рисовался чуть сдвинутым и «доезжал» вверх-влево
    // (заголовок «Эпизоды», вход, возврат на релиз), а на приставке это выглядело как рывок
    fadeIn(tween(Motion.Medium, delayMillis = Motion.ScreenOverlap, easing = Motion.Decelerate))

private val ScreenExit: ExitTransition = fadeOut(tween(Motion.Short, easing = Motion.Standard))

// Назад: прежний экран проявляется сразу, без паузы «fade-through» (уходящий гаснет быстрее).
// Вход на релиз ощущался мгновенным, а возврат — с задержкой около полсекунды: к паузе 100 мс
// добавлялась сборка прежнего экрана (каталог, главная)
private val ScreenPopEnter: EnterTransition = fadeIn(tween(Motion.Medium, easing = Motion.Decelerate))

private val ScreenPopExit: ExitTransition = fadeOut(tween(Motion.Short - 50, easing = Motion.Standard))

/**
 * Заставка перехода по ссылке (карточка на главном экране телевизора): по какой ссылке экран закрыт, null — открыт.
 * Держится, пока экран ссылки не нарисован ([screenShown] вернулся), но не дольше [COVER_MAX_MS].
 *
 * Ожидание — по своему счётчику, а не по `link`: ссылку сразу отмечают обработанной (null), и
 * ожидание, привязанное к ней, отменялось раньше, чем снимало заставку. Звук серии шёл, а экран
 * оставался чёрным навсегда (#24, обычно со второго запуска с главного экрана ТВ).
 */
@Composable
internal fun rememberLinkCover(link: LinkTarget?, screenShown: suspend () -> Unit): State<LinkTarget?> {
    val cover = remember { mutableStateOf(link) }
    var last by remember { mutableStateOf(link) }
    var seq by remember { mutableIntStateOf(0) }
    LaunchedEffect(link) { if (link != null) { cover.value = link; last = link; seq++ } }
    LaunchedEffect(seq) {
        if (seq == 0) return@LaunchedEffect
        // новая ссылка, пока ждали прежнюю: прежнее ожидание сняло заставку в finally — ставим снова
        cover.value = last
        try {
            withTimeoutOrNull(COVER_MAX_MS) { screenShown() }
        } finally {
            cover.value = null
        }
    }
    return cover
}

/** Предохранитель. С запасом: занятая приставка запускает приложение с нуля и плеер дольше трёх секунд. */
private const val COVER_MAX_MS = 8_000L
