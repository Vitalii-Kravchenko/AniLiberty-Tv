package com.anilibertytv.box.feature.catalog

import com.anilibertytv.box.core.designsystem.quietZone
import com.anilibertytv.box.feature.common.returnFocus
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import com.anilibertytv.box.core.designsystem.followFocus
import com.anilibertytv.box.core.designsystem.Motion
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import com.anilibertytv.box.feature.common.keepErrorWhileLoading
import com.anilibertytv.box.feature.common.rememberTvGridState
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.anilibertytv.box.R
import com.anilibertytv.box.core.data.CatalogRefs
import com.anilibertytv.box.core.designsystem.AppButton
import com.anilibertytv.box.core.designsystem.rememberFocusMemory
import com.anilibertytv.box.core.designsystem.AppColors
import com.anilibertytv.box.core.designsystem.AppDimens
import com.anilibertytv.box.core.designsystem.AppIcons
import com.anilibertytv.box.core.designsystem.AppType
import com.anilibertytv.box.core.designsystem.FilterChip
import com.anilibertytv.box.core.designsystem.JustifiedFlow
import com.anilibertytv.box.core.designsystem.edgeFade
import com.anilibertytv.box.core.designsystem.FocusScale
import com.anilibertytv.box.core.designsystem.GridDimens
import com.anilibertytv.box.core.designsystem.Skeleton
import com.anilibertytv.box.core.designsystem.requestFocusAfterFrame
import com.anilibertytv.box.core.designsystem.rememberAfterFirstFrame
import com.anilibertytv.box.core.designsystem.rememberInteractions
import com.anilibertytv.box.core.util.Format
import com.anilibertytv.box.core.util.PagedState
import com.anilibertytv.box.core.util.UiState
import com.anilibertytv.box.feature.common.ErrorState
import com.anilibertytv.box.feature.common.GridSkeleton
import com.anilibertytv.box.feature.common.ReleaseGrid
import com.anilibertytv.box.feature.common.ReleaseGridCard
import com.anilibertytv.box.feature.common.SideSheet
import com.anilibertytv.box.navigation.OnPageStart
import com.anilibertytv.box.navigation.RailItem
import com.anilibertytv.shared.catalog.CatalogFilter
import com.anilibertytv.shared.model.ReleaseDto

/** Действия каталога — отдельно от ViewModel, чтобы экран можно было показать в тестах. */
interface CatalogActions {
    fun update(change: (CatalogFilter) -> CatalogFilter)
    fun reset()
    fun loadMore()
    fun retry()
    fun lucky()
    fun open(key: String)
}

@Composable
fun CatalogScreen(onOpenRelease: (String) -> Unit, viewModel: CatalogViewModel = hiltViewModel()) {
    val refs by viewModel.refs.collectAsStateWithLifecycle()
    val filter by viewModel.filter.collectAsStateWithLifecycle()
    val results by viewModel.results.collectAsStateWithLifecycle()
    val lucky by viewModel.luckyLoading.collectAsStateWithLifecycle()
    LaunchedEffect(viewModel) { viewModel.open.collect(onOpenRelease) }
    DisposableEffect(viewModel) { onDispose { viewModel.cancelLucky() } }
    LifecycleResumeEffect(Unit) {
        viewModel.onShown()
        onPauseOrDispose { }
    }
    val actions = remember(viewModel, onOpenRelease) {
        object : CatalogActions {
            override fun update(change: (CatalogFilter) -> CatalogFilter) = viewModel.update(change)
            override fun reset() = viewModel.reset()
            override fun loadMore() = viewModel.loadMore()
            override fun retry() = viewModel.retry()
            override fun lucky() = viewModel.lucky()
            override fun open(key: String) = onOpenRelease(key)
        }
    }
    CatalogContent(refs, filter, results, lucky, actions)
}

private enum class Sheet { Genres, More }

/**
 * Каталог (§4.7, макет 15): слева панель фильтров, справа количество, активные фильтры чипами
 * (OK снимает) и сетка постеров с подгрузкой.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun CatalogContent(
    refs: UiState<CatalogRefs>,
    filter: CatalogFilter,
    results: PagedState<ReleaseDto>,
    luckyLoading: Boolean,
    actions: CatalogActions,
) {
    val large = LocalDensity.current.fontScale > 1.15f
    val panelScroll = rememberScrollState()
    val gridState = rememberTvGridState()
    val sortFocus = remember { FocusRequester() }
    val panelFocus = remember { FocusRequester() }
    val restore = remember { FocusRequester() }
    // → из панели фильтров — на первую целиком видимую карточку (левую в верхнем ряду), а не на ту,
    // что оказалась на одной высоте с пунктом слева
    val gridEntry = remember { FocusRequester() }
    // «Сбросить фильтры» исчезает вместе с фильтрами: фокус заранее уходит на сортировку, иначе он
    // пропадал с кнопкой и раскрывалось боковое меню
    val scope = rememberCoroutineScope()
    val reset = {
        runCatching { sortFocus.requestFocus() }
        actions.reset()
        // сортировка тоже сбросилась — кадром позже фокус на той, что выбрана теперь
        scope.launch { sortFocus.requestFocusAfterFrame() }
        Unit
    }
    val entryIndex by remember {
        derivedStateOf { gridState.layoutInfo.visibleItemsInfo.firstOrNull { it.offset.y >= 0 }?.index ?: gridState.firstVisibleItemIndex }
    }
    // фокус возвращается на карточку, с которой открыли релиз (§6.5), или на «Мне повезёт»
    val memory = rememberFocusMemory<Int>()
    var lastFocus by memory
    var sheet by remember { mutableStateOf<Sheet?>(null) }

    // сетку — кадром позже панели (переход с другой вкладки был одним кадром в 120–150 мс).
    // Когда фокус возвращается на карточку, сетка нужна сразу
    val gridReady = rememberAfterFirstFrame(enabled = lastFocus == null)
    val refsReady by rememberUpdatedState(refs !is UiState.Loading)
    val failedPage by rememberUpdatedState(results.items.isEmpty() && results.error != null)
    // «Каталог» выбран в меню (§4.2): наверх и фокус на текущую сортировку
    OnPageStart(RailItem.Catalog) {
        lastFocus = null
        panelScroll.scrollTo(0)
        gridState.requestScrollToItem(0)
        // первый вход: сортировки ещё грузятся, а без них фокус достался бы «Мне повезёт».
        // Ждём чуть меньше, чем запасной путь меню ([Motion.ScreenFallbackMs])
        withTimeoutOrNull(Motion.ScreenFallbackMs - 50) { snapshotFlow { refsReady }.first { it } }
        // нет интернета: фокус уже на «Повторить» экрана ошибки, а панель вернула бы его на «Мне повезёт»
        if (!failedPage) sortFocus.requestFocusAfterFrame()
    }
    // «Мне повезёт» — не в сетке: на неё возвращаемся сразу
    val wasLucky = remember { lastFocus == LUCKY }
    returnFocus(memory, if (wasLucky) listOf(LUCKY) else results.items.map { it.id }, gridState, restore, otherwise = sortFocus, first = false)
    // новые фильтры — сетка с начала
    LaunchedEffect(results.firstLoad) { if (results.firstLoad) gridState.scrollToItem(0) }

    Row(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .width(if (large) 340.dp else 280.dp)
                .fillMaxHeight()
                .background(AppColors.Surface)
                // сплошь мелкие кнопки и подписи: летящее над ними только мешало бы
                .quietZone()
                .focusProperties {
                    // requestFocus внутри onExit перенаправляет фокус; не вышло — обычный переход
                    onExit = {
                        if (requestedFocusDirection == FocusDirection.Right && results.items.isNotEmpty()) runCatching { gridEntry.requestFocus() }
                    }
                }
                .focusGroup()
                // вход в панель без памяти о месте — на сортировку; вернулись с «Мне повезёт» — на неё
                .focusRestorer(if (lastFocus == LUCKY) restore else panelFocus)
                .focusGroup()
                .verticalScroll(panelScroll)
                .followFocus()
                .padding(start = 28.dp, end = 20.dp, top = AppDimens.SafeV + 8.dp, bottom = AppDimens.SafeV + 16.dp),
        ) {
            PanelTitle(
                luckyLoading, actions::lucky,
                Modifier
                    .then(if (lastFocus == LUCKY) Modifier.focusRequester(restore) else Modifier)
                    .onFocusChanged { if (it.isFocused) lastFocus = LUCKY },
            )
            when (val refs = refs.keepErrorWhileLoading()) {
                is UiState.Content -> FilterPanel(refs.data, filter, actions, sortFocus, panelFocus, onReset = reset, onSheet = { sheet = it })
                is UiState.Error -> {
                    Spacer(Modifier.height(20.dp))
                    Text(stringResource(R.string.catalog_refs_error), style = AppType.Body, color = AppColors.Muted)
                    Spacer(Modifier.height(12.dp))
                    AppButton(stringResource(R.string.action_retry), onClick = actions::retry, icon = AppIcons.Refresh, modifier = Modifier.focusRequester(sortFocus))
                }
                else -> PanelSkeleton()
            }
        }
        Column(Modifier.weight(1f).fillMaxHeight().padding(top = AppDimens.SafeV + 8.dp)) {
            ResultsHeader(refs, filter, results, actions, onEmptied = { runCatching { sortFocus.requestFocus() } })
            Spacer(Modifier.height(6.dp))
            val pad = PaddingValues(start = 20.dp, end = 32.dp, top = GridDimens.FocusRoom, bottom = AppDimens.SafeV + 24.dp)
            val failed = keepErrorWhileLoading(results.error, results.loading)
            when {
                results.items.isEmpty() && failed != null -> Box(Modifier.padding(start = 8.dp)) {
                    ErrorState(stringResource(R.string.catalog_offline_title), stringResource(R.string.catalog_offline_text), actions::retry, details = failed)
                }
                !gridReady -> Unit
                results.firstLoad -> GridSkeleton(contentPadding = pad)
                results.items.isEmpty() -> EmptyResults(filter, reset)
                else -> ReleaseGrid(
                    items = results.items,
                    state = gridState,
                    contentPadding = pad,
                    loadingMore = results.loading,
                    moreError = results.error != null,
                    onRetryMore = actions::retry,
                    onNearEnd = actions::loadMore,
                ) { r, i, w ->
                    ReleaseGridCard(
                        r, w, actions::open,
                        Modifier
                            .then(if (r.id == lastFocus) Modifier.focusRequester(restore) else Modifier)
                            .then(if (i == entryIndex) Modifier.focusRequester(gridEntry) else Modifier)
                            .onFocusChanged { if (it.isFocused) lastFocus = r.id },
                    )
                }
            }
        }
    }

    val data = (refs as? UiState.Content)?.data
    if (data != null) {
        when (sheet) {
            Sheet.Genres -> GenresSheet(data, filter, actions, onClose = { sheet = null })
            Sheet.More -> MoreFiltersSheet(data, filter, actions, onClose = { sheet = null })
            null -> Unit
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PanelTitle(luckyLoading: Boolean, onLucky: () -> Unit, luckyModifier: Modifier) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.catalog_title), style = AppType.H1, maxLines = 1)
        AppButton(
            stringResource(R.string.catalog_lucky),
            onClick = { if (!luckyLoading) onLucky() },
            icon = AppIcons.Shuffle,
            modifier = luckyModifier,
        )
    }
}

/** Память фокуса: релиз открыла кнопка «Мне повезёт», а не карточка сетки (id карточек больше нуля). */
private const val LUCKY = -1

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilterPanel(
    refs: CatalogRefs,
    filter: CatalogFilter,
    actions: CatalogActions,
    sortFocus: FocusRequester,
    panelFocus: FocusRequester,
    onReset: () -> Unit,
    onSheet: (Sheet) -> Unit,
) {
    Section(stringResource(R.string.catalog_sorting))
    Chips {
        refs.sorting.forEach { s ->
            val selected = filter.sorting == s.value
            FilterChip(
                s.label, selected,
                onClick = { actions.update { it.copy(sorting = s.value) } },
                fill = true, modifier = Modifier.then(if (selected) Modifier.focusRequester(sortFocus).focusRequester(panelFocus) else Modifier),
            )
        }
    }
    Section(stringResource(R.string.catalog_type))
    Chips {
        refs.types.forEach { t ->
            val v = t.value ?: return@forEach
            FilterChip(t.description ?: v, v in filter.types, onClick = { actions.update { it.copy(types = it.types.toggle(v)) } }, fill = true)
        }
    }
    // жанры: первые шесть и те, что выбирали за этот показ, — чипы не прыгают под фокусом
    var shownGenres by remember { mutableStateOf(refs.genres.take(6).map { it.id }.toSet()) }
    val visible = refs.genres.filter { it.id in shownGenres || it.id in filter.genres }
    if (visible.any { it.id !in shownGenres }) shownGenres = shownGenres + visible.map { it.id }
    Section(stringResource(R.string.catalog_genres), filter.genres.size.takeIf { it > 0 }?.let { stringResource(R.string.catalog_selected, it) })
    Chips {
        visible.forEach { g ->
            FilterChip(g.name, g.id in filter.genres, onClick = { actions.update { it.copy(genres = it.genres.toggle(g.id)) } }, fill = true)
        }
        FilterChip(stringResource(R.string.catalog_all_genres, refs.genres.size), false, onClick = { onSheet(Sheet.Genres) }, trailing = AppIcons.ChevronRight, fill = true)
    }
    Spacer(Modifier.height(20.dp))
    val more = filter.seasons.size + filter.ageRatings.size + filter.publishStatuses.size + filter.productionStatuses.size +
        (if (filter.yearFrom != null || filter.yearTo != null) 1 else 0)
    PanelLink(stringResource(R.string.catalog_more), more, onClick = { onSheet(Sheet.More) })
    if (!filter.isDefault) {
        Spacer(Modifier.height(16.dp))
        AppButton(stringResource(R.string.catalog_reset), onClick = onReset, icon = AppIcons.Close)
    }
}

@Composable
private fun Section(title: String, suffix: String? = null) {
    Spacer(Modifier.height(20.dp))
    Text(
        androidx.compose.ui.text.buildAnnotatedString {
            append(title)
            if (suffix != null) {
                pushStyle(androidx.compose.ui.text.SpanStyle(color = AppColors.Faint, fontWeight = androidx.compose.ui.text.font.FontWeight.Normal))
                append(" · ")
                append(suffix)
                pop()
            }
        },
        style = AppType.BodyStrong.copy(fontSize = AppType.BodyL.fontSize),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
    Spacer(Modifier.height(10.dp))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Chips(content: @Composable () -> Unit) {
    // ряды ровные с обоих краёв, подписи по центру — без «рваного» правого края
    JustifiedFlow(Modifier.fillMaxWidth(), content = content)
}

/** «Больше фильтров  +5 ›» — строка-ссылка на боковую панель. */
@Composable
private fun PanelLink(text: String, count: Int, onClick: () -> Unit) {
    Surface(
        interactionSource = rememberInteractions(),
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = FocusScale.Button),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = AppColors.Fill,
            contentColor = AppColors.Text,
            focusedContainerColor = AppColors.Text,
            focusedContentColor = AppColors.Bg,
        ),
    ) {
        // высота кнопки — и у строки: иначе Surface кладёт её к верху
        Row(Modifier.heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            // с крупным текстом без значка — иначе подпись не помещается
            if (LocalDensity.current.fontScale <= 1.15f) {
                Icon(AppIcons.Settings, contentDescription = null, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(14.dp))
            }
            Text(text, style = AppType.Label, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (count > 0) {
                Spacer(Modifier.width(8.dp))
                Text("+$count", style = AppType.Label, maxLines = 1)
            }
            Spacer(Modifier.width(6.dp))
            Icon(AppIcons.ChevronRight, contentDescription = null, modifier = Modifier.size(18.dp))
        }
    }
}

/** Активный фильтр над сеткой и как его снять. */
private data class Active(val key: String, val label: String, val remove: (CatalogFilter) -> CatalogFilter)

private fun activeFilters(refs: CatalogRefs?, f: CatalogFilter, yearsLabel: String?): List<Active> = buildList {
    if (f.sorting != CatalogFilter.DEFAULT_SORTING) {
        add(Active("sort", refs?.sorting?.firstOrNull { it.value == f.sorting }?.label ?: f.sorting) { it.copy(sorting = CatalogFilter.DEFAULT_SORTING) })
    }
    f.types.forEach { v -> add(Active("t:$v", refs?.types?.firstOrNull { it.value == v }?.description ?: v) { it.copy(types = it.types - v) }) }
    f.genres.forEach { id -> add(Active("g:$id", refs?.genres?.firstOrNull { it.id == id }?.name ?: id.toString()) { it.copy(genres = it.genres - id) }) }
    if (yearsLabel != null) add(Active("years", yearsLabel) { it.copy(yearFrom = null, yearTo = null) })
    f.seasons.forEach { v -> add(Active("s:$v", refs?.seasons?.firstOrNull { it.value == v }?.description ?: v) { it.copy(seasons = it.seasons - v) }) }
    f.ageRatings.forEach { v -> add(Active("a:$v", refs?.ageRatings?.firstOrNull { it.value == v }?.label ?: v) { it.copy(ageRatings = it.ageRatings - v) }) }
    f.publishStatuses.forEach { v -> add(Active("p:$v", refs?.publishStatuses?.firstOrNull { it.value == v }?.description ?: v) { it.copy(publishStatuses = it.publishStatuses - v) }) }
    f.productionStatuses.forEach { v -> add(Active("v:$v", refs?.productionStatuses?.firstOrNull { it.value == v }?.description ?: v) { it.copy(productionStatuses = it.productionStatuses - v) }) }
}

@Composable
private fun yearsLabel(f: CatalogFilter): String? {
    val from = f.yearFrom
    val to = f.yearTo
    return when {
        from != null && to != null -> stringResource(R.string.catalog_years_range, minOf(from, to), maxOf(from, to))
        from != null -> stringResource(R.string.catalog_years_from, from)
        to != null -> stringResource(R.string.catalog_years_to, to)
        else -> null
    }
}

/** «1 948 релизов» и активные фильтры чипами: OK снимает фильтр, фокус переходит на соседний. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun ResultsHeader(
    refs: UiState<CatalogRefs>,
    filter: CatalogFilter,
    results: PagedState<ReleaseDto>,
    actions: CatalogActions,
    onEmptied: () -> Unit,
) {
    val res = LocalResources.current
    val active = activeFilters((refs as? UiState.Content)?.data, filter, yearsLabel(filter))
    val requesters = remember(active.size) { List(active.size) { FocusRequester() } }
    var refocus by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(active.size, refocus) {
        val i = refocus ?: return@LaunchedEffect
        refocus = null
        if (active.isEmpty()) runCatching { onEmptied() } else requesters[minOf(i, active.lastIndex)].requestFocusAfterFrame()
    }
    Row(Modifier.padding(start = 20.dp).heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        val total = results.total
        Text(
            if (total == null) " " else res.getQuantityString(R.plurals.catalog_count, total, Format.thousands(total)),
            style = AppType.H2,
            maxLines = 1,
            modifier = Modifier.widthIn(min = 120.dp),
        )
        if (active.isNotEmpty()) {
            Spacer(Modifier.width(12.dp))
            val listState = rememberLazyListState()
            LazyRow(
                state = listState,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(start = 4.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                modifier = Modifier
                    // ряд кончается у края безопасной зоны и плавно гаснет там, где есть ещё чипы, —
                    // а не обрезается краем экрана посреди подписи
                    .padding(end = AppDimens.SafeH)
                    .edgeFade(listState)
                    .focusRestorer()
                    .focusGroup(),
            ) {
                itemsIndexed(active, key = { _, a -> a.key }) { i, a ->
                    FilterChip(
                        a.label, true,
                        onClick = {
                            actions.update(a.remove)
                            refocus = i
                        },
                        trailing = AppIcons.Close,
                        modifier = Modifier.focusRequester(requesters[i]),
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyResults(filter: CatalogFilter, onReset: () -> Unit) {
    Column(Modifier.padding(start = 20.dp, top = 24.dp).widthIn(max = 520.dp)) {
        Icon(AppIcons.Search, contentDescription = null, tint = AppColors.Faint, modifier = Modifier.size(40.dp))
        Spacer(Modifier.height(16.dp))
        Text(stringResource(R.string.catalog_empty_title), style = AppType.H2)
        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.catalog_empty_text), style = AppType.Body, color = AppColors.Muted)
        if (!filter.isDefault) {
            Spacer(Modifier.height(20.dp))
            AppButton(stringResource(R.string.catalog_reset), onClick = onReset, icon = AppIcons.Close, primary = true)
        }
    }
}

@Composable
private fun PanelSkeleton() {
    Column(Modifier.padding(top = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Skeleton(Modifier.width(120.dp).height(18.dp))
        repeat(3) { Skeleton(Modifier.fillMaxWidth(0.8f).height(40.dp)) }
        Spacer(Modifier.height(8.dp))
        Skeleton(Modifier.width(80.dp).height(18.dp))
        repeat(2) { Skeleton(Modifier.fillMaxWidth(0.9f).height(40.dp)) }
    }
}

/** Все 35 жанров (мультивыбор). Выбор применяется сразу, сетка обновится через 500 мс. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GenresSheet(refs: CatalogRefs, filter: CatalogFilter, actions: CatalogActions, onClose: () -> Unit) {
    val first = remember { FocusRequester() }
    SideSheet(
        title = stringResource(R.string.catalog_genres),
        onClose = onClose,
        width = 600.dp,
        footer = { SheetFooter(onClose, onClear = if (filter.genres.isEmpty()) null else ({ actions.update { it.copy(genres = emptySet()) } })) },
    ) {
        LaunchedEffect(Unit) { first.requestFocusAfterFrame() }
        Text(stringResource(R.string.catalog_genres_and), style = AppType.Caption, color = AppColors.Faint)
        Spacer(Modifier.height(14.dp))
        Chips {
            refs.genres.forEachIndexed { i, g ->
                FilterChip(
                    g.name, g.id in filter.genres,
                    onClick = { actions.update { it.copy(genres = it.genres.toggle(g.id)) } },
                    fill = true, modifier = Modifier.then(if (i == 0) Modifier.focusRequester(first) else Modifier),
                )
            }
        }
    }
}

/** «Больше фильтров»: сезон, возраст, статусы выхода и озвучки, годы. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MoreFiltersSheet(refs: CatalogRefs, filter: CatalogFilter, actions: CatalogActions, onClose: () -> Unit) {
    val first = remember { FocusRequester() }
    val extra = filter.seasons.isNotEmpty() || filter.ageRatings.isNotEmpty() || filter.publishStatuses.isNotEmpty() ||
        filter.productionStatuses.isNotEmpty() || filter.yearFrom != null || filter.yearTo != null
    SideSheet(
        title = stringResource(R.string.catalog_more),
        onClose = onClose,
        footer = {
            SheetFooter(
                onClose,
                onClear = if (!extra) null else ({
                    actions.update {
                        it.copy(seasons = emptySet(), ageRatings = emptySet(), publishStatuses = emptySet(), productionStatuses = emptySet(), yearFrom = null, yearTo = null)
                    }
                }),
            )
        },
    ) {
        LaunchedEffect(Unit) { first.requestFocusAfterFrame() }
        Text(stringResource(R.string.catalog_season), style = AppType.BodyStrong)
        Spacer(Modifier.height(10.dp))
        Chips {
            refs.seasons.forEachIndexed { i, s ->
                val v = s.value ?: return@forEachIndexed
                FilterChip(
                    s.description ?: v, v in filter.seasons,
                    onClick = { actions.update { it.copy(seasons = it.seasons.toggle(v)) } },
                    fill = true, modifier = Modifier.then(if (i == 0) Modifier.focusRequester(first) else Modifier),
                )
            }
        }
        SheetSection(stringResource(R.string.catalog_age))
        Chips {
            refs.ageRatings.forEach { a ->
                val v = a.value ?: return@forEach
                FilterChip(a.label ?: v, v in filter.ageRatings, onClick = { actions.update { it.copy(ageRatings = it.ageRatings.toggle(v)) } }, fill = true)
            }
        }
        SheetSection(stringResource(R.string.catalog_publish))
        Chips {
            refs.publishStatuses.forEach { p ->
                val v = p.value ?: return@forEach
                FilterChip(p.description ?: v, v in filter.publishStatuses, onClick = { actions.update { it.copy(publishStatuses = it.publishStatuses.toggle(v)) } }, fill = true)
            }
        }
        SheetSection(stringResource(R.string.catalog_production))
        Chips {
            refs.productionStatuses.forEach { p ->
                val v = p.value ?: return@forEach
                FilterChip(p.description ?: v, v in filter.productionStatuses, onClick = { actions.update { it.copy(productionStatuses = it.productionStatuses.toggle(v)) } }, fill = true)
            }
        }
        SheetSection(stringResource(R.string.catalog_year_from))
        YearRow(refs.years.reversed(), filter.yearFrom) { y -> actions.update { it.copy(yearFrom = y) } }
        SheetSection(stringResource(R.string.catalog_year_to))
        YearRow(refs.years.reversed(), filter.yearTo) { y -> actions.update { it.copy(yearTo = y) } }
    }
}

@Composable
private fun SheetSection(title: String) {
    Spacer(Modifier.height(22.dp))
    Text(title, style = AppType.BodyStrong)
    Spacer(Modifier.height(10.dp))
}

/** Годы в одну прокручиваемую строку: «Любой», затем от новых к старым. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun YearRow(years: List<Int>, selected: Int?, onSelect: (Int?) -> Unit) {
    val state = rememberLazyListState(initialFirstVisibleItemIndex = selected?.let { years.indexOf(it).coerceAtLeast(0) } ?: 0)
    LazyRow(
        state = state,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(vertical = 4.dp, horizontal = 4.dp),
        modifier = Modifier.fillMaxWidth().focusRestorer().focusGroup(),
    ) {
        item(key = "any") {
            FilterChip(stringResource(R.string.catalog_year_any), selected == null, onClick = { onSelect(null) })
        }
        items(years.size, key = { years[it] }) { i ->
            val y = years[i]
            FilterChip(y.toString(), selected == y, onClick = { onSelect(y) })
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SheetFooter(onClose: () -> Unit, onClear: (() -> Unit)?) {
    val done = remember { FocusRequester() }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        AppButton(stringResource(R.string.action_done), onClick = onClose, icon = AppIcons.Check, primary = true, modifier = Modifier.focusRequester(done))
        // кнопка сейчас исчезнет — фокус на «Готово»
        if (onClear != null) AppButton(stringResource(R.string.catalog_reset), onClick = { runCatching { done.requestFocus() }; onClear() }, icon = AppIcons.Close)
    }
}
