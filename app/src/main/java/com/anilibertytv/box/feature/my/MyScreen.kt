package com.anilibertytv.box.feature.my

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
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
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
import com.anilibertytv.shared.account.FavoriteSort
import com.anilibertytv.shared.account.HistoryItemDto
import com.anilibertytv.shared.account.HistoryPeriod
import com.anilibertytv.shared.image.ImageUrlResolver
import com.anilibertytv.shared.player.PlaybackRules
import kotlinx.coroutines.delay

/** Действия экрана «Моё». */
data class MyActions(
    val select: (MyTab) -> Unit = {},
    val setSort: (FavoriteSort) -> Unit = {},
    val setPeriod: (HistoryPeriod?) -> Unit = {},
    val loadMore: () -> Unit = {},
    val retry: () -> Unit = {},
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
        MyActions(viewModel::select, viewModel::setSort, viewModel::setPeriod, viewModel::loadMore, viewModel::retry, onOpenRelease, onPlay, onLogin)
    }
    val offline by viewModel.offline.collectAsStateWithLifecycle()
    MyContent(signedIn, page, counts, sort, period, actions, offline)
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
) {
    if (signedIn == false) {
        GuestPlaceholder(actions.login)
        return
    }
    val tab = page.tab
    val firstTab = remember { FocusRequester() }
    val restore = remember { FocusRequester() }
    val tabs = rememberLazyListState()
    val grid = rememberLazyGridState()
    var lastFocus by rememberSaveable { mutableStateOf<Int?>(null) }
    var focusedTab by remember { mutableStateOf<MyTab?>(null) }
    var sheet by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val ok = lastFocus != null && restore.requestFocusAfterFrame()
        if (!ok) firstTab.requestFocusAfterFrame()
    }
    OnPageStart(RailItem.My) {
        lastFocus = null
        tabs.scrollToItem(0)
        grid.scrollToItem(0)
        firstTab.requestFocusAfterFrame()
    }
    LaunchedEffect(focusedTab) {
        val t = focusedTab ?: return@LaunchedEffect
        delay(300)
        actions.select(t)
    }
    LaunchedEffect(tab) { grid.scrollToItem(0) }

    Column(Modifier.fillMaxSize().padding(top = AppDimens.SafeV + 8.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 40.dp, end = AppDimens.SafeH), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.my_title), style = AppType.H1, maxLines = 1, modifier = Modifier.weight(1f))
            if (offline) {
                OfflineBadge(edge = false)
                Spacer(Modifier.width(12.dp))
            }
            when (tab) {
                MyTab.Favorites -> AppButton(sortName(sort), onClick = { sheet = true }, icon = AppIcons.Sort, trailingIcon = AppIcons.ChevronDown)
                MyTab.History -> AppButton(periodName(period), onClick = { sheet = true }, icon = AppIcons.History, trailingIcon = AppIcons.ChevronDown)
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
        val pad = PaddingValues(start = 28.dp, end = AppDimens.SafeH, top = GridDimens.FocusRoom, bottom = AppDimens.SafeV + 24.dp)
        val minCols = gridMinColumns(6)
        val st = if (tab == MyTab.History) page.history else page.releases
        when {
            signedIn == null || st.firstLoad -> GridSkeleton(minColumns = minCols, contentPadding = pad)
            st.items.isEmpty() && st.error != null -> ErrorState(stringResource(R.string.my_error_title), stringResource(R.string.catalog_offline_text), actions.retry, details = st.error)
            st.items.isEmpty() -> EmptyTab(tab)
            tab == MyTab.History -> {
                val items = page.history.items
                ReleaseGrid(
                    items = items.map { it.episode!!.release!! },
                    state = grid, minColumns = minCols, contentPadding = pad,
                    loadingMore = st.loading, moreError = st.error != null, onRetryMore = actions.retry, onNearEnd = actions.loadMore, enterFirst = true,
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
                    loadingMore = st.loading, moreError = st.error != null, onRetryMore = actions.retry, onNearEnd = actions.loadMore, enterFirst = true,
                ) { r, i, w ->
                    val m = items[i]
                    val total = r.episodesTotal?.takeIf { it > 0 }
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
    if (sheet) {
        when (tab) {
            MyTab.Favorites -> OptionSheet(
                title = stringResource(R.string.my_sort_title),
                options = FavoriteSort.entries.map { it to sortName(it) },
                selected = sort,
                onPick = { actions.setSort(it); sheet = false },
                onClose = { sheet = false },
            )
            MyTab.History -> OptionSheet(
                title = stringResource(R.string.my_period_title),
                options = listOf<HistoryPeriod?>(null, HistoryPeriod.Today, HistoryPeriod.Yesterday, HistoryPeriod.Week, HistoryPeriod.Month).map { it to periodName(it) },
                selected = period,
                onPick = { actions.setPeriod(it); sheet = false },
                onClose = { sheet = false },
            )
            else -> sheet = false
        }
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
        metaShort = stringResource(R.string.my_episode, n),
        progress = if (h.isWatched) 1f else dur?.let { (h.time / it).toFloat() },
        onClick = onClick,
        modifier = modifier,
    )
}

@Composable
fun tabName(t: MyTab): String = when (t) {
    MyTab.Favorites -> stringResource(R.string.my_favorites)
    MyTab.History -> stringResource(R.string.my_history)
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
