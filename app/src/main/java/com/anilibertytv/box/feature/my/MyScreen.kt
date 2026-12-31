package com.anilibertytv.box.feature.my

import com.anilibertytv.box.core.designsystem.FocusMemory
import com.anilibertytv.box.feature.download.hasDownloads
import com.anilibertytv.box.feature.download.DownloadsList
import com.anilibertytv.box.feature.download.DownloadsEmpty
import com.anilibertytv.box.feature.common.returnFocus
import com.anilibertytv.box.feature.common.StartOver
import com.anilibertytv.box.feature.common.keepErrorWhileLoading
import com.anilibertytv.box.feature.common.rememberTvGridState
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import com.anilibertytv.box.feature.common.OfflineBadge
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.anilibertytv.box.R
import com.anilibertytv.box.core.designsystem.AppButton
import com.anilibertytv.box.core.designsystem.rememberFocusMemory
import com.anilibertytv.box.core.designsystem.AppColors
import com.anilibertytv.box.core.designsystem.AppDimens
import com.anilibertytv.box.core.designsystem.AppIcons
import com.anilibertytv.box.core.designsystem.AppType
import com.anilibertytv.box.core.designsystem.FilterChip
import com.anilibertytv.box.core.designsystem.GridDimens
import com.anilibertytv.box.core.designsystem.GridPoster
import com.anilibertytv.box.core.designsystem.RowTrailing
import com.anilibertytv.box.core.designsystem.SettingsRow
import com.anilibertytv.box.core.designsystem.edgeFade
import com.anilibertytv.box.core.designsystem.requestFocusAfterFrame
import com.anilibertytv.box.core.designsystem.yearAndType
import com.anilibertytv.box.feature.common.ErrorState
import com.anilibertytv.box.feature.common.GridSkeleton
import com.anilibertytv.box.feature.common.ReleaseGrid
import com.anilibertytv.box.feature.common.SideSheet
import com.anilibertytv.box.feature.common.gridMinColumns
import com.anilibertytv.box.feature.common.routeKey
import com.anilibertytv.box.feature.release.collectionName
import com.anilibertytv.box.navigation.OnPageStart
import com.anilibertytv.box.navigation.PlayerRoute
import com.anilibertytv.box.navigation.RailItem
import com.anilibertytv.shared.catalog.totalFor
import com.anilibertytv.shared.account.FavoriteFilter
import com.anilibertytv.shared.account.FavoriteRefs
import com.anilibertytv.shared.account.FavoriteSort
import com.anilibertytv.shared.account.HistoryItemDto
import com.anilibertytv.shared.account.HistoryPeriod
import com.anilibertytv.shared.account.HistoryStatus
import com.anilibertytv.box.core.util.UiState
import com.anilibertytv.box.core.designsystem.JustifiedFlow
import com.anilibertytv.box.feature.catalog.toggle
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import com.anilibertytv.shared.image.ImageUrlResolver
import com.anilibertytv.shared.player.PlaybackRules
import kotlinx.coroutines.delay

/** Действия экрана «Моё». */
data class MyActions(
    val select: (MyTab) -> Unit = {},
    val setSort: (FavoriteSort) -> Unit = {},
    val setPeriod: (HistoryPeriod?) -> Unit = {},
    val setStatus: (HistoryStatus?) -> Unit = {},
    val setFilter: (FavoriteFilter) -> Unit = {},
    val loadRefs: (force: Boolean) -> Unit = {},
    val loadMore: () -> Unit = {},
    val retry: () -> Unit = {},
    /** Сеть вернулась: сохранённая вкладка тихо перечитывается. */
    val online: () -> Unit = {},
    val openRelease: (String) -> Unit = {},
    val play: (PlayerRoute) -> Unit = {},
    val login: () -> Unit = {},
)

@Composable
fun MyScreen(onOpenRelease: (String) -> Unit, onPlay: (PlayerRoute) -> Unit, onLogin: () -> Unit, viewModel: MyViewModel = hiltViewModel()) {
    val signedIn by viewModel.signedIn.collectAsStateWithLifecycle()
    val page by viewModel.page.collectAsStateWithLifecycle()
    val counts by viewModel.counts.collectAsStateWithLifecycle()
    val sort by viewModel.sort.collectAsStateWithLifecycle()
    val period by viewModel.period.collectAsStateWithLifecycle()
    LifecycleResumeEffect(Unit) {
        viewModel.onShown()
        onPauseOrDispose { }
    }
    val actions = remember(viewModel) {
        MyActions(
            select = viewModel::select, setSort = viewModel::setSort, setPeriod = viewModel::setPeriod,
            setStatus = viewModel::setStatus, setFilter = viewModel::setFilter, loadRefs = viewModel::loadRefs,
            loadMore = viewModel::loadMore, retry = viewModel::retry, online = viewModel::retryIfOffline, openRelease = onOpenRelease, play = onPlay, login = onLogin,
        )
    }
    val offline by viewModel.offline.collectAsStateWithLifecycle()
    val status by viewModel.status.collectAsStateWithLifecycle()
    val filter by viewModel.filter.collectAsStateWithLifecycle()
    val refs by viewModel.refs.collectAsStateWithLifecycle()
    MyContent(signedIn, page, counts, sort, period, actions, offline, status, filter, refs)
}

/**
 * «Моё» (макет 20, §4.10): вкладки со счётчиками, справа — сортировка избранного или период
 * истории, ниже сетка постеров с «Эпизод 4 из 12», полосой просмотренного и «НОВАЯ СЕРИЯ».
 * Вкладка открывается, когда фокус задержался на ней 300 мс: пролистывая вкладки, не дёргаем сервер
 * (у него предел 60 запросов в минуту).
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun MyContent(
    signedIn: Boolean?,
    page: MyPage,
    counts: Map<MyTab, Int>,
    sort: FavoriteSort,
    period: HistoryPeriod?,
    actions: MyActions,
    offline: Boolean = false,
    status: HistoryStatus? = null,
    filter: FavoriteFilter = FavoriteFilter(),
    refs: UiState<FavoriteRefs>? = null,
    /** Вкладка «Загружено»: свой список со своей моделью. */
    downloads: @Composable (otherwise: FocusRequester, memory: FocusMemory<String>) -> Unit = { otherwise, seen ->
        DownloadsList(actions.play, actions.openRelease, otherwise = otherwise, enter = false, memory = seen) {
            Box(Modifier.padding(start = 40.dp, top = 32.dp, end = AppDimens.SafeH)) { DownloadsEmpty() }
        }
    },
) {
    if (signedIn == false) {
        // скачанное лежит на приставке и гостю видно так же, как и вошедшему (§5.6)
        if (hasDownloads()) GuestDownloads(actions) else GuestPlaceholder(actions.login)
        return
    }
    val tab = page.tab
    val firstTab = remember { FocusRequester() }
    val restore = remember { FocusRequester() }
    val tabs = rememberLazyListState()
    val grid = rememberTvGridState()
    val memory = rememberFocusMemory<Int>()
    var lastFocus by memory
    var focusedTab by remember { mutableStateOf<MyTab?>(null) }
    var sheet by remember { mutableStateOf<MySheet?>(null) }

    val shownKeys = if (tab == MyTab.History) page.history.items.mapNotNull { it.episode?.release?.id } else page.releases.items.map { it.release.id }
    // «Загружено» — свой список и своё место в нём; с неё ушли на другую вкладку — фокус уже на вкладках
    var downloadsSeen by remember { mutableStateOf(false) }
    val downloadsMemory = rememberFocusMemory<String>()
    val returning = if (tab == MyTab.Downloads) {
        LaunchedEffect(Unit) {
            // вернулись из плеера — фокус на ту же серию ставит сам список
            if (!downloadsSeen && focusedTab == null && downloadsMemory.value == null) firstTab.requestFocusAfterFrame()
            downloadsSeen = true
            lastFocus = null
        }
        false
    } else {
        LaunchedEffect(Unit) { downloadsMemory.value = null }
        returnFocus(memory, shownKeys.takeIf { signedIn == true }, grid, restore, otherwise = firstTab, first = !downloadsSeen)
    }
    OnPageStart(RailItem.My) {
        lastFocus = null
        downloadsMemory.value = null
        tabs.scrollToItem(0)
        // открыта одна из последних вкладок («Загружено»): в начале ряда её нет, фокус вставал на
        // «Избранное», и через миг открывалось оно
        val chip = tabs.layoutInfo.visibleItemsInfo.firstOrNull { it.index == tab.ordinal }
        if (chip == null || chip.offset + chip.size > tabs.layoutInfo.viewportEndOffset) tabs.scrollToItem(tab.ordinal)
        grid.requestScrollToItem(0)
        firstTab.requestFocusAfterFrame()
    }
    LaunchedEffect(focusedTab) {
        val t = focusedTab ?: return@LaunchedEffect
        delay(300)
        actions.select(t)
    }
    StartOver(grid, tab.name)
    // «Сбросить фильтры» исчезает вместе с фильтрами: фокус заранее уходит на вкладку, иначе он
    // пропадал с кнопкой и раскрывалось боковое меню
    val toTab = { runCatching { firstTab.requestFocus() } }

    Column(Modifier.fillMaxSize().padding(top = AppDimens.SafeV + 8.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 40.dp, end = AppDimens.SafeH), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.my_title), style = AppType.H1, maxLines = 1, modifier = Modifier.weight(1f))
            if (offline) {
                OfflineBadge(actions.online, edge = false)
                Spacer(Modifier.width(12.dp))
            }
            // «Фильтры» — у избранного и коллекций. Без сети их всё равно не загрузить — кнопку
            // прячем, чтобы строка не теснилась
            if (tab != MyTab.History && tab != MyTab.Downloads && !offline) {
                AppButton(
                    stringResource(R.string.my_filters),
                    onClick = { actions.loadRefs(false); sheet = MySheet.Filters },
                    icon = AppIcons.Filter,
                    extra = filter.count.takeIf { it > 0 }?.toString(),
                )
                if (tab == MyTab.Favorites) Spacer(Modifier.width(12.dp))
            }
            when (tab) {
                MyTab.Favorites -> {
                    AppButton(sortName(sort), onClick = { sheet = MySheet.Sort }, icon = AppIcons.Sort, trailingIcon = AppIcons.ChevronDown)
                }
                MyTab.History -> {
                    AppButton(statusName(status), onClick = { sheet = MySheet.Status }, icon = AppIcons.Eye, trailingIcon = AppIcons.ChevronDown)
                    Spacer(Modifier.width(12.dp))
                    AppButton(periodName(period), onClick = { sheet = MySheet.Period }, icon = AppIcons.History, trailingIcon = AppIcons.ChevronDown)
                }
                else -> Unit
            }
        }
        Spacer(Modifier.height(14.dp))
        LazyRow(
            state = tabs,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(start = 36.dp, end = AppDimens.SafeH, top = 6.dp, bottom = 6.dp),
            modifier = Modifier.fillMaxWidth().edgeFade(tabs).focusRestorer(firstTab).focusGroup(),
        ) {
            items(MyTab.entries, key = { it.name }) { t ->
                FilterChip(
                    text = tabName(t),
                    selected = t == tab,
                    onClick = { focusedTab = null; actions.select(t) },
                    trailingText = counts[t]?.toString(),
                    modifier = Modifier
                        .then(if (t == tab) Modifier.focusRequester(firstTab) else Modifier)
                        .onFocusChanged { if (it.isFocused) focusedTab = t },
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        if (tab == MyTab.Downloads) {
            downloads(firstTab, downloadsMemory)
            return@Column
        }
        val pad = PaddingValues(start = 28.dp, end = AppDimens.SafeH, top = GridDimens.FocusRoom, bottom = AppDimens.SafeV + 24.dp)
        val minCols = gridMinColumns(6)
        val st = if (tab == MyTab.History) page.history else page.releases
        val failed = keepErrorWhileLoading(st.error, st.loading)
        when {
            st.items.isEmpty() && failed != null -> ErrorState(stringResource(R.string.my_error_title), stringResource(R.string.catalog_offline_text), actions.retry, details = failed)
            signedIn == null || st.firstLoad -> GridSkeleton(minColumns = minCols, contentPadding = pad)
            st.items.isEmpty() && tab != MyTab.History && !filter.isEmpty -> FilteredEmpty { toTab(); actions.setFilter(FavoriteFilter()) }
            st.items.isEmpty() && tab == MyTab.History && (period != null || status != null) ->
                FilteredEmpty { toTab(); actions.setPeriod(null); actions.setStatus(null) }
            st.items.isEmpty() -> EmptyTab(tab)
            tab == MyTab.History -> {
                val items = page.history.items
                ReleaseGrid(
                    items = items.map { it.episode!!.release!! },
                    state = grid, minColumns = minCols, contentPadding = pad,
                    loadingMore = st.loading, moreError = st.error != null, onRetryMore = actions.retry, onNearEnd = actions.loadMore, enterFirst = true, back = restore.takeIf { returning },
                ) { r, i, w ->
                    val h = items[i]
                    HistoryPoster(h, w, onClick = { actions.play(historyRoute(h)) }, modifier = Modifier
                        .then(if (r.id == lastFocus) Modifier.focusRequester(restore) else Modifier)
                        .onFocusChanged { if (it.hasFocus) lastFocus = r.id })
                }
            }
            else -> {
                val items = page.releases.items
                ReleaseGrid(
                    items = items.map { it.release },
                    state = grid, minColumns = minCols, contentPadding = pad,
                    loadingMore = st.loading, moreError = st.error != null, onRetryMore = actions.retry, onNearEnd = actions.loadMore, enterFirst = true, back = restore.takeIf { returning },
                ) { r, i, w ->
                    val m = items[i]
                    val total = totalFor(m.lastNumber ?: 0, r.episodesTotal)
                    GridPoster(
                        title = r.name.main,
                        poster = ImageUrlResolver.resolve(r.poster?.best()),
                        width = w,
                        rating = r.rating?.average,
                        meta = when {
                            m.lastNumber != null && total != null -> stringResource(R.string.my_episode_of, m.lastNumber, total)
                            m.lastNumber != null -> stringResource(R.string.my_episode, m.lastNumber)
                            else -> r.yearAndType()
                        },
                        metaShort = m.lastNumber?.let { stringResource(R.string.my_episode, it) },
                        progress = m.progress,
                        newEpisode = m.newEpisode,
                        onClick = { actions.openRelease(r.routeKey) },
                        modifier = Modifier
                            .then(if (r.id == lastFocus) Modifier.focusRequester(restore) else Modifier)
                            .onFocusChanged { if (it.hasFocus) lastFocus = r.id },
                    )
                }
            }
        }
    }
    when (sheet) {
        MySheet.Sort -> OptionSheet(
            title = stringResource(R.string.my_sort_title),
            options = FavoriteSort.entries.map { it to sortName(it) },
            selected = sort,
            onPick = { actions.setSort(it); sheet = null },
            onClose = { sheet = null },
        )
        MySheet.Period -> OptionSheet(
            title = stringResource(R.string.my_period_title),
            options = listOf<HistoryPeriod?>(null, HistoryPeriod.Today, HistoryPeriod.Yesterday, HistoryPeriod.Week, HistoryPeriod.Month).map { it to periodName(it) },
            selected = period,
            onPick = { actions.setPeriod(it); sheet = null },
            onClose = { sheet = null },
        )
        MySheet.Status -> OptionSheet(
            title = stringResource(R.string.my_status_title),
            options = listOf<HistoryStatus?>(null, HistoryStatus.Unwatched, HistoryStatus.Watched).map { it to statusName(it) },
            selected = status,
            onPick = { actions.setStatus(it); sheet = null },
            onClose = { sheet = null },
        )
        MySheet.Filters -> FavoriteFilterSheet(
            refs = refs,
            filter = filter,
            collections = tab.collection != null,
            onApply = actions.setFilter,
            onRetry = { actions.loadRefs(true) },
            onClose = { sheet = null },
        )
        null -> Unit
    }
}

/** Эпизод из истории: открывает плеер с места остановки (досмотренный — сначала). */
private fun historyRoute(h: HistoryItemDto): PlayerRoute {
    val r = h.episode!!.release!!
    return PlayerRoute(r.routeKey, h.episodeId, startSec = if (h.isWatched) 0 else h.time.toInt())
}

@Composable
private fun HistoryPoster(h: HistoryItemDto, width: androidx.compose.ui.unit.Dp, onClick: () -> Unit, modifier: Modifier) {
    val ep = h.episode!!
    val r = ep.release!!
    val n = ep.number
    val dur = ep.duration?.takeIf { it > 0 }
    GridPoster(
        title = r.name.main,
        poster = ImageUrlResolver.resolve(r.poster?.best()),
        width = width,
        rating = r.rating?.average,
        meta = if (h.isWatched) stringResource(R.string.my_history_watched, n) else stringResource(R.string.my_history_at, n, PlaybackRules.clock(h.time.toLong())),
        // «Эпизод 1 · 8:03» шире постера: место остановки важнее слова «Эпизод»
        metaShort = if (h.isWatched) stringResource(R.string.my_episode, n) else stringResource(R.string.my_history_at_short, n, PlaybackRules.clock(h.time.toLong())),
        metaTiny = stringResource(R.string.my_episode, n),
        progress = if (h.isWatched) 1f else dur?.let { (h.time / it).toFloat() },
        onClick = onClick,
        modifier = modifier,
    )
}

@Composable
fun tabName(t: MyTab): String = when (t) {
    MyTab.Favorites -> stringResource(R.string.my_favorites)
    MyTab.History -> stringResource(R.string.my_history)
    MyTab.Downloads -> stringResource(R.string.download_title)
    else -> collectionName(t.collection!!)
}

@Composable
private fun sortName(s: FavoriteSort): String = stringResource(
    when (s) {
        FavoriteSort.FreshDesc -> R.string.sort_fresh_desc
        FavoriteSort.FreshAsc -> R.string.sort_fresh_asc
        FavoriteSort.CreatedDesc -> R.string.sort_created_desc
        FavoriteSort.CreatedAsc -> R.string.sort_created_asc
        FavoriteSort.RatingDesc -> R.string.sort_rating_desc
        FavoriteSort.RatingAsc -> R.string.sort_rating_asc
        FavoriteSort.YearDesc -> R.string.sort_year_desc
        FavoriteSort.YearAsc -> R.string.sort_year_asc
    },
)

@Composable
private fun periodName(p: HistoryPeriod?): String = stringResource(
    when (p) {
        null -> R.string.my_period_all
        HistoryPeriod.Today -> R.string.my_period_today
        HistoryPeriod.Yesterday -> R.string.my_period_yesterday
        HistoryPeriod.Week -> R.string.my_period_week
        HistoryPeriod.Month -> R.string.my_period_month
    },
)

/** Какая боковая панель открыта. */
private enum class MySheet { Sort, Filters, Period, Status }

@Composable
private fun statusName(s: HistoryStatus?): String = stringResource(
    when (s) {
        null -> R.string.my_status_all
        HistoryStatus.Unwatched -> R.string.my_status_unwatched
        HistoryStatus.Watched -> R.string.my_status_watched
    },
)

/**
 * «Фильтры избранного» (§4.10): жанр, тип, год, возраст — только то, что есть в избранном.
 * Выбор копится в черновике и применяется при закрытии панели: один запрос на всё (§10.1).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FavoriteFilterSheet(
    refs: UiState<FavoriteRefs>?,
    filter: FavoriteFilter,
    collections: Boolean,
    onApply: (FavoriteFilter) -> Unit,
    onRetry: () -> Unit,
    onClose: () -> Unit,
) {
    var draft by remember { mutableStateOf(filter) }
    val first = remember { FocusRequester() }
    val done = remember { FocusRequester() }
    val close = { onApply(draft); onClose() }
    val loaded = refs as? UiState.Content
    SideSheet(
        title = stringResource(if (collections) R.string.my_filters_title_col else R.string.my_filters_title),
        onClose = close,
        width = 600.dp,
        footer = {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                AppButton(stringResource(R.string.action_done), onClick = close, icon = AppIcons.Check, primary = true, modifier = Modifier.focusRequester(done))
                if (!draft.isEmpty) AppButton(stringResource(R.string.catalog_reset), onClick = { runCatching { done.requestFocus() }; draft = FavoriteFilter() }, icon = AppIcons.Close)
            }
        },
    ) {
        val r = loaded?.data
        val any = r != null && (r.genres.isNotEmpty() || r.types.isNotEmpty() || r.years.isNotEmpty() || r.ageRatings.isNotEmpty())
        LaunchedEffect(refs is UiState.Content) { if (any) first.requestFocusAfterFrame() else done.requestFocusAfterFrame() }
        when {
            refs is UiState.Error -> {
                Text(stringResource(R.string.my_filters_error), style = AppType.Body, color = AppColors.Muted)
                Spacer(Modifier.height(14.dp))
                AppButton(stringResource(R.string.action_retry), onClick = onRetry, icon = AppIcons.Refresh)
            }
            r == null -> Text(stringResource(R.string.my_filters_loading), style = AppType.Body, color = AppColors.Muted)
            !any -> Text(stringResource(if (collections) R.string.my_filters_none_col else R.string.my_filters_none), style = AppType.Body, color = AppColors.Muted)
            else -> {
                Text(stringResource(if (collections) R.string.my_filters_hint_col else R.string.my_filters_hint), style = AppType.Caption, color = AppColors.Faint)
                var firstSet = false
                fun Modifier.firstFocus(): Modifier = if (firstSet) this else { firstSet = true; focusRequester(first) }
                if (r.genres.isNotEmpty()) {
                    FilterSection(stringResource(R.string.catalog_genres))
                    Text(stringResource(R.string.catalog_genres_and), style = AppType.Caption, color = AppColors.Faint)
                    Spacer(Modifier.height(10.dp))
                    JustifiedFlow(Modifier.fillMaxWidth()) {
                        r.genres.forEach { g ->
                            FilterChip(g.name, g.id in draft.genres, onClick = { draft = draft.copy(genres = draft.genres.toggle(g.id)) }, fill = true, modifier = Modifier.firstFocus())
                        }
                    }
                }
                if (r.types.isNotEmpty()) {
                    FilterSection(stringResource(R.string.catalog_type))
                    JustifiedFlow(Modifier.fillMaxWidth()) {
                        r.types.forEach { t ->
                            val v = t.value ?: return@forEach
                            FilterChip(t.description ?: v, v in draft.types, onClick = { draft = draft.copy(types = draft.types.toggle(v)) }, fill = true, modifier = Modifier.firstFocus())
                        }
                    }
                }
                if (r.years.isNotEmpty()) {
                    FilterSection(stringResource(R.string.my_filters_year))
                    JustifiedFlow(Modifier.fillMaxWidth()) {
                        r.years.forEach { y ->
                            FilterChip(y.toString(), y in draft.years, onClick = { draft = draft.copy(years = draft.years.toggle(y)) }, fill = true, modifier = Modifier.firstFocus())
                        }
                    }
                }
                if (r.ageRatings.isNotEmpty()) {
                    FilterSection(stringResource(R.string.catalog_age))
                    JustifiedFlow(Modifier.fillMaxWidth()) {
                        r.ageRatings.forEach { a ->
                            val v = a.value ?: return@forEach
                            FilterChip(a.label ?: v, v in draft.ageRatings, onClick = { draft = draft.copy(ageRatings = draft.ageRatings.toggle(v)) }, fill = true, modifier = Modifier.firstFocus())
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FilterSection(title: String) {
    Spacer(Modifier.height(22.dp))
    Text(title, style = AppType.BodyStrong)
    Spacer(Modifier.height(10.dp))
}

/** Пусто из-за фильтров: подсказка и «Сбросить фильтры». */
@Composable
private fun FilteredEmpty(onReset: () -> Unit) {
    Column(Modifier.padding(start = 40.dp, top = 32.dp, end = AppDimens.SafeH)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(AppIcons.Filter, contentDescription = null, tint = AppColors.Faint, modifier = Modifier.size(28.dp))
            Spacer(Modifier.width(12.dp))
            Text(
                stringResource(R.string.my_filtered_empty), style = AppType.BodyL, color = AppColors.Muted,
                maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 640.dp),
            )
        }
        Spacer(Modifier.height(16.dp))
        AppButton(stringResource(R.string.catalog_reset), onClick = onReset, icon = AppIcons.Close)
    }
}

/** Боковая панель с вариантами и ✓ у выбранного. */
@Composable
private fun <T> OptionSheet(title: String, options: List<Pair<T, String>>, selected: T, onPick: (T) -> Unit, onClose: () -> Unit) {
    val focus = remember { FocusRequester() }
    SideSheet(title = title, onClose = onClose, width = 460.dp) {
        options.forEach { (value, name) ->
            SettingsRow(
                name, null, RowTrailing.Check(value == selected), onClick = { onPick(value) },
                modifier = if (value == selected) Modifier.focusRequester(focus) else Modifier,
            )
            Spacer(Modifier.height(4.dp))
        }
        LaunchedEffect(Unit) { focus.requestFocusAfterFrame() }
    }
}

@Composable
private fun EmptyTab(tab: MyTab) {
    Row(Modifier.padding(start = 40.dp, top = 32.dp, end = AppDimens.SafeH), verticalAlignment = Alignment.CenterVertically) {
        Icon(if (tab == MyTab.History) AppIcons.History else AppIcons.Heart, contentDescription = null, tint = AppColors.Faint, modifier = Modifier.size(28.dp))
        Spacer(Modifier.width(12.dp))
        Text(
            stringResource(
                when (tab) {
                    MyTab.Favorites -> R.string.my_empty_favorites
                    MyTab.History -> R.string.my_empty_history
                    else -> R.string.my_empty_collection
                },
            ),
            style = AppType.BodyL, color = AppColors.Muted, maxLines = 3, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 640.dp),
        )
    }
}

/** Гость со скачанными сериями: они, а «Войти» — кнопкой вверху. */
@Composable
private fun GuestDownloads(actions: MyActions) {
    val login = remember { FocusRequester() }
    val first = remember { FocusRequester() }
    OnPageStart(RailItem.My) { if (!first.requestFocusAfterFrame()) login.requestFocusAfterFrame() }
    Column(Modifier.fillMaxSize().padding(top = AppDimens.SafeV + 8.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 40.dp, end = AppDimens.SafeH), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.download_title), style = AppType.H1, maxLines = 1, modifier = Modifier.weight(1f))
            AppButton(stringResource(R.string.rail_login), onClick = actions.login, icon = AppIcons.User, modifier = Modifier.focusRequester(login))
        }
        Spacer(Modifier.height(4.dp))
        DownloadsList(actions.play, actions.openRelease, otherwise = login, first = first) { DownloadsEmpty() }
    }
}

/** Гость: что здесь будет и кнопка «Войти» (§4.10). */
@Composable
private fun GuestPlaceholder(onLogin: () -> Unit) {
    val focus = remember { FocusRequester() }
    OnPageStart(RailItem.My) { focus.requestFocusAfterFrame() }
    LaunchedEffect(Unit) { focus.requestFocusAfterFrame() }
    Box(Modifier.fillMaxSize().padding(horizontal = AppDimens.SafeH), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.widthIn(max = 560.dp)) {
            Icon(AppIcons.Heart, contentDescription = null, tint = AppColors.Brand, modifier = Modifier.size(48.dp))
            Spacer(Modifier.height(18.dp))
            Text(stringResource(R.string.my_guest_title), style = AppType.H2, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(10.dp))
            Text(stringResource(R.string.my_guest_text), style = AppType.Body, color = AppColors.Muted, textAlign = TextAlign.Center, maxLines = 4, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(24.dp))
            AppButton(stringResource(R.string.rail_login), onClick = onLogin, icon = AppIcons.User, primary = true, modifier = Modifier.focusRequester(focus))
        }
    }
}
