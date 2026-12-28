package com.anilibertytv.box.feature.schedule

import com.anilibertytv.box.feature.common.returnFocus
import com.anilibertytv.box.feature.common.StartOver
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.anilibertytv.box.core.util.Freshness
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.anilibertytv.box.R
import com.anilibertytv.box.core.util.Format
import androidx.compose.ui.platform.LocalResources
import com.anilibertytv.box.core.account.LibraryRepository
import com.anilibertytv.box.core.account.SessionRepository
import com.anilibertytv.box.core.datastore.UiPrefs
import com.anilibertytv.shared.catalog.totalFor
import com.anilibertytv.shared.account.CollectionType
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import androidx.compose.ui.Alignment
import com.anilibertytv.box.core.designsystem.AppColors
import com.anilibertytv.box.core.designsystem.rememberFocusMemory
import com.anilibertytv.box.core.designsystem.AppDimens
import com.anilibertytv.box.core.designsystem.AppIcons
import com.anilibertytv.box.core.designsystem.AppType
import com.anilibertytv.box.core.designsystem.FilterChip
import com.anilibertytv.box.core.designsystem.GridDimens
import com.anilibertytv.box.core.designsystem.GridPoster
import com.anilibertytv.box.core.designsystem.edgeFade
import com.anilibertytv.box.core.designsystem.requestFocusAfterFrame
import com.anilibertytv.box.core.designsystem.yearAndType
import com.anilibertytv.box.core.util.UiState
import com.anilibertytv.box.feature.common.ErrorState
import com.anilibertytv.box.feature.common.GridSkeleton
import com.anilibertytv.box.feature.common.ReleaseGrid
import com.anilibertytv.box.feature.common.gridMinColumns
import com.anilibertytv.box.feature.common.routeKey
import com.anilibertytv.box.navigation.OnPageStart
import com.anilibertytv.box.navigation.RailItem
import com.anilibertytv.shared.api.AniLibertyApi
import com.anilibertytv.shared.image.ImageUrlResolver
import com.anilibertytv.shared.model.ScheduleItemDto
import com.anilibertytv.shared.schedule.groupByDay
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Неделя расписания: релизы по дням 1 (Пн) … 7 (Вс). */
typealias Week = Map<Int, List<ScheduleItemDto>>

/** Расписание (§4.9): `/anime/schedule/week`, сгруппированное по дню выхода. */
@HiltViewModel
class ScheduleViewModel @Inject constructor(
    private val api: AniLibertyApi,
    private val prefs: UiPrefs,
    private val cache: com.anilibertytv.box.core.data.DiskCache,
    @dagger.hilt.android.qualifiers.ApplicationContext private val context: android.content.Context,
    session: SessionRepository,
    library: LibraryRepository,
) : ViewModel() {
    private val _week = MutableStateFlow<UiState<Week>>(UiState.Loading)
    val week: StateFlow<UiState<Week>> = _week.asStateFlow()

    /** Сегодня: 1 — понедельник … 7 — воскресенье. Меняется, если приложение не закрывали до завтра. */
    private val _today = MutableStateFlow(Freshness.today().dayOfWeek.value)
    val today: StateFlow<Int> = _today.asStateFlow()

    private val fresh = Freshness(com.anilibertytv.box.core.data.DiskCache.SCHEDULE_TTL_MS)

    /** Расписание снова на экране. */
    fun onShown() {
        _today.value = Freshness.today().dayOfWeek.value
        if (fresh.stale()) load(force = true)
    }

    /**
     * «Мои» релизы для чипа «Только мои» (§4.9): избранное и коллекции «Смотрю» / «Запланировано».
     * `null` — гость, чипа нет.
     */
    val mine: StateFlow<Set<Int>?> = combine(session.session, library.favorites, library.collections) { s, fav, col ->
        if (!s.isUser) null
        else fav + col.filterValues { it == CollectionType.Watching || it == CollectionType.Planned }.keys
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val mineOnly: StateFlow<Boolean> = prefs.scheduleMineOnly.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    fun toggleMine() {
        viewModelScope.launch { prefs.setScheduleMineOnly(!mineOnly.value) }
    }

    /** Без сети показано сохранённое расписание (§6.4). */
    private val _offline = MutableStateFlow(false)
    val offline: StateFlow<Boolean> = _offline.asStateFlow()

    private var loading: Job? = null

    init {
        load()
    }

    /** Сначала из кеша на диске (свежий — до 1 ч — в сеть не ходит), затем из сети (§6.4). */
    fun load(force: Boolean = false) {
        if (_week.value !is UiState.Content) _week.value = UiState.Loading
        // новый запрос важнее прежнего: тот мог зависнуть без сети и упасть позже — уже после удачного ответа
        loading?.cancel()
        loading = viewModelScope.launch {
            val serializer = kotlinx.serialization.builtins.ListSerializer(ScheduleItemDto.serializer())
            if (_week.value !is UiState.Content) {
                val saved = cache.read(KEY, serializer)
                if (saved != null && saved.value.isNotEmpty()) {
                    _week.value = UiState.Content(groupByDay(saved.value))
                    fresh.loaded(saved.savedAt)
                    // без сети плашка нужна и свежему расписанию — как на главной
                    _offline.value = !com.anilibertytv.box.core.util.isOnline(context)
                    if (!force && !_offline.value && saved.fresh(com.anilibertytv.box.core.data.DiskCache.SCHEDULE_TTL_MS)) return@launch
                }
            }
            try {
                val items = api.scheduleWeek()
                if (items.isNotEmpty()) cache.write(KEY, serializer, items)
                _week.value = UiState.Content(groupByDay(items))
                fresh.loaded()
                _offline.value = false
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (_week.value is UiState.Content) _offline.value = true
                else _week.value = UiState.Error(e.message ?: e::class.simpleName.orEmpty())
            }
        }
    }

    private companion object {
        const val KEY = "schedule:week"
    }
}

@Composable
fun ScheduleScreen(onOpenRelease: (String) -> Unit, viewModel: ScheduleViewModel = hiltViewModel()) {
    val week by viewModel.week.collectAsStateWithLifecycle()
    val mine by viewModel.mine.collectAsStateWithLifecycle()
    val mineOnly by viewModel.mineOnly.collectAsStateWithLifecycle()
    val offline by viewModel.offline.collectAsStateWithLifecycle()
    val today by viewModel.today.collectAsStateWithLifecycle()
    LifecycleResumeEffect(Unit) {
        viewModel.onShown()
        onPauseOrDispose { }
    }
    ScheduleContent(week, today, onOpenRelease, { viewModel.load(force = true) }, mine, mineOnly, viewModel::toggleMine, offline)
}

/**
 * Расписание (макет 19): заголовок с подсказкой «±1 день», вкладки дней со счётчиками (сегодня
 * подписано, открыт изначально) и сетка постеров с «Ждём 11-й из 24» или «7 эпизод». День
 * меняется, как только фокус встаёт на вкладку: данные уже загружены, ждать нечего.
 * С аккаунтом справа от заголовка — чип «Только мои» со счётчиком на неделю (§4.9).
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun ScheduleContent(
    week: UiState<Week>,
    today: Int,
    onOpen: (String) -> Unit,
    onRetry: () -> Unit,
    mine: Set<Int>? = null,
    mineOnly: Boolean = false,
    onToggleMine: () -> Unit = {},
    offline: Boolean = false,
) {
    var day by rememberSaveable { mutableIntStateOf(today) }
    val memory = rememberFocusMemory<Int>()
    var lastFocus by memory
    val todayTab = remember { FocusRequester() }
    val restore = remember { FocusRequester() }
    val tabs = rememberLazyListState()
    val grid = rememberTvGridState()
    val names = stringArrayResource(R.array.schedule_days)

    // вкладка открытого дня: на неё ведёт ↑ после возврата с карточки, а не на «Сегодня»
    val dayTab = remember { FocusRequester() }
    OnPageStart(RailItem.Schedule) {
        lastFocus = null
        day = today
        tabs.scrollToItem(0)
        grid.requestScrollToItem(0)
        todayTab.requestFocusAfterFrame()
    }
    StartOver(grid, "$day")
    // наступил другой день, а приложение не закрывали: открываем его вкладку. Фокус — на неё же:
    // он стоял на вчерашней вкладке или на карточке, которой в новом дне нет
    var known by rememberSaveable { mutableIntStateOf(today) }
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(today) {
        if (today == known) return@LaunchedEffect
        known = today
        day = today
        lastFocus = null
        if (focused) todayTab.requestFocusAfterFrame()
    }

    Column(Modifier.fillMaxSize().onFocusChanged { focused = it.hasFocus }.padding(top = AppDimens.SafeV + 8.dp)) {
        val all = (week as? UiState.Content)?.data
        // фильтр «Только мои»: считаем один раз на смену недели, списка или чипа, а не на каждый кадр
        val data = remember(all, mine, mineOnly) {
            if (all == null || mine == null || !mineOnly) all else all.mapValues { (_, v) -> v.filter { it.release.id in mine } }
        }
        val returning = returnFocus(memory, data?.get(day)?.map { it.release.id }, grid, restore, otherwise = dayTab, first = false)
        val mineCount = remember(all, mine) { if (all == null || mine == null) null else all.values.sumOf { d -> d.count { it.release.id in mine } } }
        Column(Modifier.padding(start = 40.dp, end = AppDimens.SafeH)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.schedule_title), style = AppType.H1, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (mine != null) {
                    Spacer(Modifier.width(16.dp))
                    FilterChip(
                        text = stringResource(R.string.schedule_mine),
                        selected = mineOnly,
                        onClick = onToggleMine,
                        leading = if (mineOnly) AppIcons.HeartFilled else AppIcons.Heart,
                        trailingText = mineCount?.toString(),
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            // без сети плашка встаёт на место подсказки: строка заголовка на 720p и так тесная (§6.4)
            if (offline) com.anilibertytv.box.feature.common.OfflineBadge(onRetry, edge = false)
            else Text(stringResource(R.string.schedule_hint), style = AppType.Body, color = AppColors.Muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.height(14.dp))
        LazyRow(
            state = tabs,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(start = 36.dp, end = AppDimens.SafeH, top = 6.dp, bottom = 6.dp),
            modifier = Modifier.fillMaxWidth().edgeFade(tabs).focusRestorer(dayTab).focusGroup(),
        ) {
            items(7) { i ->
                val d = i + 1
                val name = if (d == today) stringResource(R.string.schedule_today, names[i]) else names[i]
                FilterChip(
                    text = name,
                    selected = d == day,
                    onClick = { day = d },
                    trailingText = data?.get(d)?.size?.toString(),
                    modifier = Modifier
                        .then(if (d == today) Modifier.focusRequester(todayTab) else Modifier)
                        .then(if (d == day) Modifier.focusRequester(dayTab) else Modifier)
                        .onFocusChanged { if (it.isFocused) day = d },
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        val pad = PaddingValues(start = 28.dp, end = AppDimens.SafeH, top = GridDimens.FocusRoom, bottom = AppDimens.SafeV + 24.dp)
        val minCols = gridMinColumns(6)
        when (val week = week.keepErrorWhileLoading()) {
            is UiState.Content -> {
                val items = data?.get(day).orEmpty()
                if (items.isEmpty()) {
                    Row(Modifier.padding(start = 40.dp, top = 32.dp, end = AppDimens.SafeH)) {
                        Icon(AppIcons.Schedule, contentDescription = null, tint = AppColors.Faint, modifier = Modifier.size(28.dp))
                        Spacer(Modifier.width(12.dp))
                        Text(stringResource(if (mineOnly && mine != null) R.string.schedule_empty_mine else R.string.schedule_empty), style = AppType.BodyL, color = AppColors.Muted)
                    }
                } else {
                    ReleaseGrid(
                        items = items.map { it.release },
                        state = grid,
                        minColumns = minCols,
                        contentPadding = pad,
                        enterFirst = true,
                        back = restore.takeIf { returning },
                    ) { r, i, w ->
                        val item = items[i]
                        val (meta, accent) = scheduleLabel(item)
                        val next = item.nextEpisodeNumber
                        GridPoster(
                            title = r.name.main,
                            poster = ImageUrlResolver.resolve(r.poster?.best()),
                            width = w,
                            rating = r.rating?.average,
                            releaseId = r.id,
                            meta = meta ?: r.yearAndType(),
                            metaAccent = accent,
                            metaShort = when {
                                accent || meta == null -> null
                                next != null && next > 0 -> stringResource(R.string.schedule_waiting_open, next)
                                else -> stringResource(R.string.schedule_complete_short)
                            },
                            // крупный текст: «Сезон вышел» шире постера
                            metaTiny = if (item.fullSeasonReleased && !accent && (next == null || next <= 0)) stringResource(R.string.schedule_complete_tiny) else null,
                            // когда именно вышла (`published_at`) — отдельной строкой: колонка узкая
                            metaSub = if (accent) releasedAt(item) else emptyList(),
                            onClick = { onOpen(r.routeKey) },
                            modifier = Modifier
                                .then(if (r.id == lastFocus) Modifier.focusRequester(restore) else Modifier)
                                .onFocusChanged { if (it.hasFocus) lastFocus = r.id },
                        )
                    }
                }
            }
            is UiState.Error -> Box(Modifier.padding(start = 0.dp)) {
                ErrorState(stringResource(R.string.schedule_error_title), stringResource(R.string.catalog_offline_text), onRetry, details = week.message)
            }
            else -> GridSkeleton(minColumns = minCols, contentPadding = pad)
        }
    }
}

/** «сегодня в 14:30», а если не влезает — «сегодня». Пусто, если серия вышла давно или дата неизвестна. */
@Composable
private fun releasedAt(item: ScheduleItemDto): List<String> {
    val res = LocalResources.current
    val iso = item.publishedEpisode?.publishedAt
    val at = Format.published(res, iso) ?: return emptyList()
    return listOfNotNull(at, Format.relativeDay(res, iso)).distinct()
}

/** Подпись под постером: вышедшая на неделе серия (акцент) или какую ждём. */
@Composable
private fun scheduleLabel(item: ScheduleItemDto): Pair<String?, Boolean> {
    val published = item.publishedEpisode?.ordinal?.toInt()
    val next = item.nextEpisodeNumber
    val total = totalFor(next ?: 0, item.release.episodesTotal)
    return when {
        published != null && published > 0 -> stringResource(R.string.schedule_released, published) to true
        next != null && next > 0 && total != null -> stringResource(R.string.schedule_waiting, next, total) to false
        next != null && next > 0 -> stringResource(R.string.schedule_waiting_open, next) to false
        item.fullSeasonReleased -> stringResource(R.string.schedule_complete) to false
        else -> null to false
    }
}
