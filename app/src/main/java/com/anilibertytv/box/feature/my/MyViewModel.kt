package com.anilibertytv.box.feature.my

import com.anilibertytv.box.core.util.Freshness
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.anilibertytv.box.core.account.LibraryRepository
import com.anilibertytv.box.core.account.Session
import com.anilibertytv.box.core.account.SessionRepository
import com.anilibertytv.box.core.account.SyncRepository
import com.anilibertytv.box.core.data.DiskCache
import com.anilibertytv.box.core.database.ProgressRepository
import com.anilibertytv.box.core.database.ReleaseSeen
import com.anilibertytv.box.core.util.PagedState
import com.anilibertytv.box.core.util.Pager
import com.anilibertytv.box.core.util.UiState
import com.anilibertytv.shared.account.AccountApi
import com.anilibertytv.shared.account.CollectionType
import com.anilibertytv.shared.account.FavoriteFilter
import com.anilibertytv.shared.account.FavoriteRefs
import com.anilibertytv.shared.account.FavoriteSort
import com.anilibertytv.shared.account.HistoryItemDto
import com.anilibertytv.shared.account.HistoryPeriod
import com.anilibertytv.shared.account.HistoryStatus
import com.anilibertytv.shared.api.ApiJson
import com.anilibertytv.shared.account.NewEpisodes
import com.anilibertytv.shared.model.PageDto
import com.anilibertytv.shared.model.PageMetaDto
import com.anilibertytv.shared.model.ReleaseDto
import com.anilibertytv.shared.progress.LocalTimecode
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.KSerializer
import javax.inject.Inject

/** Вкладки «Моё» (§4.10) в порядке макета 20. */
enum class MyTab(val collection: CollectionType? = null) {
    Favorites,
    Watching(CollectionType.Watching),
    Planned(CollectionType.Planned),
    Watched(CollectionType.Watched),
    Postponed(CollectionType.Postponed),
    Abandoned(CollectionType.Abandoned),
    History,
    /** Серии, скачанные на приставку (§5.6): с сервером не связана. */
    Downloads,
}

/** Постер «Моё»: релиз и то, что зритель в нём видел. */
data class MyRelease(
    val release: ReleaseDto,
    /** Последний начатый эпизод на устройстве (после синхронизации — и с других устройств). */
    val lastNumber: Int?,
    /** Досмотренных эпизодов из всех вышедших: полоса внизу постера. */
    val progress: Float?,
    /** Вышла серия новее последней просмотренной (только «Избранное» и «Смотрю»). */
    val newEpisode: Boolean,
)

/** Что показывает открытая вкладка. */
data class MyPage(
    val tab: MyTab,
    val releases: PagedState<MyRelease> = PagedState(),
    val history: PagedState<HistoryItemDto> = PagedState(),
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class MyViewModel @Inject constructor(
    private val saved: SavedStateHandle,
    private val api: AccountApi,
    private val library: LibraryRepository,
    private val sync: SyncRepository,
    progress: ProgressRepository,
    session: SessionRepository,
    private val disk: DiskCache,
    downloads: com.anilibertytv.box.core.prefetch.DownloadStore,
) : ViewModel() {

    val signedIn: StateFlow<Boolean?> = session.session
        .map { if (it is Session.Unknown) null else it.isUser }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _tab = MutableStateFlow(saved.get<String>(KEY_TAB)?.let { n -> MyTab.entries.firstOrNull { it.name == n } } ?: MyTab.Favorites)
    val tab: StateFlow<MyTab> = _tab

    private val _sort = MutableStateFlow(saved.get<String>(KEY_SORT)?.let { n -> FavoriteSort.entries.firstOrNull { it.name == n } } ?: FavoriteSort.FreshDesc)
    val sort: StateFlow<FavoriteSort> = _sort

    private val _period = MutableStateFlow(saved.get<String>(KEY_PERIOD)?.let { n -> HistoryPeriod.entries.firstOrNull { it.name == n } })
    val period: StateFlow<HistoryPeriod?> = _period

    /** Статус в истории: все, не досмотренные или просмотренные эпизоды (§4.10). */
    private val _status = MutableStateFlow(saved.get<String>(KEY_STATUS)?.let { n -> HistoryStatus.entries.firstOrNull { it.name == n } })
    val status: StateFlow<HistoryStatus?> = _status

    /** Фильтры избранного: жанр, тип, год, возраст (§4.10). Переживают поворот процесса. */
    private val _filter = MutableStateFlow(
        saved.get<String>(KEY_FILTER)?.let { runCatching { ApiJson.decodeFromString(FavoriteFilter.serializer(), it) }.getOrNull() } ?: FavoriteFilter(),
    )

    /** Фильтры коллекций — один на все пять: значения для них API отдаёт общие. */
    private val _colFilter = MutableStateFlow(
        saved.get<String>(KEY_COL_FILTER)?.let { runCatching { ApiJson.decodeFromString(FavoriteFilter.serializer(), it) }.getOrNull() } ?: FavoriteFilter(),
    )

    /** Фильтр открытой вкладки: избранного или коллекций. */
    val filter: StateFlow<FavoriteFilter> = combine(_tab, _filter, _colFilter) { t, f, c -> if (t.collection != null) c else f }
        .stateIn(viewModelScope, SharingStarted.Eagerly, FavoriteFilter())

    /** Значения для фильтров: грузятся, только когда открыли «Фильтры»; null — ещё не просили. */
    private val _refs = MutableStateFlow<UiState<FavoriteRefs>?>(null)
    private val _colRefs = MutableStateFlow<UiState<FavoriteRefs>?>(null)
    val refs: StateFlow<UiState<FavoriteRefs>?> = combine(_tab, _refs, _colRefs) { t, f, c -> if (t.collection != null) c else f }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Счётчики на вкладках: из ID в памяти, без запросов. */
    val counts: StateFlow<Map<MyTab, Int>> = combine(library.favorites, library.collections, downloads.releases) { favs, cols, saved ->
        val byType = cols.values.groupingBy { it }.eachCount()
        MyTab.entries.mapNotNull { t ->
            when {
                t == MyTab.Favorites -> t to favs.size
                t.collection != null -> t to (byType[t.collection] ?: 0)
                t == MyTab.Downloads -> t to saved.sumOf { it.episodes.size }
                else -> null
            }
        }.toMap()
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    // Страницы каждой вкладки живут, пока жив экран: вернуться на вкладку — мгновенно (§10.1)
    private val pagers = HashMap<MyTab, Pager<ReleaseDto>>()
    private var historyPager: Pager<HistoryItemDto>? = null
    /** Вкладки, которые надо перечитать при следующем показе: что-то поменяли на другом экране. */
    private val stale = HashSet<MyTab>()

    private val fresh = Freshness(Freshness.SHOWN_TTL_MS)

    /** Без сети вкладка показана из сохранённой первой страницы (§6.4). */
    private val _offline = MutableStateFlow(false)
    val offline: StateFlow<Boolean> = _offline

    /**
     * Первая страница идёт через кеш на диске: из сети — сохраняем, без сети — отдаём сохранённую.
     * Остальные страницы только из сети.
     */
    private suspend fun <T> firstPageCached(key: String, item: KSerializer<T>, page: Int, load: suspend () -> PageDto<T>): PageDto<T> {
        if (page != 1) return load()
        fresh.loaded()
        val serializer = PageDto.serializer(item)
        return try {
            load().also {
                // пока шёл ответ, вышли — страница уже ничья, и следующий аккаунт её видеть не должен
                if (signedIn.value == true) disk.write(DiskCache.MY_PREFIX + key, serializer, it)
                // сайт снова отвечает: вкладки, показанные из сохранённого, перечитаются, когда их откроют
                if (_offline.value) stale += MyTab.entries - _tab.value
                _offline.value = false
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            disk.read(DiskCache.MY_PREFIX + key, serializer)?.value?.also { _offline.value = true } ?: throw e
        }
    }

    private fun pager(t: MyTab): Pager<ReleaseDto> = pagers.getOrPut(t) {
        Pager<ReleaseDto>(viewModelScope, key = { it.id }, saved, "pages_${t.name}") { page ->
            val type = t.collection
            val f = if (type == null) _filter.value else _colFilter.value
            val load: suspend () -> PageDto<ReleaseDto> = {
                if (type == null) api.favorites(page, PAGE, _sort.value, filter = f) else api.collection(type, page, PAGE, filter = f)
            }
            // с фильтрами не сохраняем: без сети показываем ошибку, а не чужую выборку
            if (!f.isEmpty) load() else firstPageCached(if (type == null) "${t.name}:${_sort.value.name}" else t.name, ReleaseDto.serializer(), page, load)
        }.also { it.reset() }
    }

    // одна карточка на релиз: история идёт от свежих, поэтому остаётся последний просмотренный эпизод
    private fun history(): Pager<HistoryItemDto> = historyPager ?: Pager<HistoryItemDto>(viewModelScope, key = { it.episode?.releaseId ?: it.id }, saved, "pages_History") { page ->
        firstPageCached("History:${_period.value?.name}:${_status.value?.name}", HistoryItemDto.serializer(), page) {
            val h = api.history(page, PAGE, _period.value, _status.value)
            PageDto(h.data.filter { it.episode?.release != null }, PageMetaDto(h.meta.pagination))
        }
    }.also { historyPager = it; it.reset() }

    val page: StateFlow<MyPage> = combine(_tab, signedIn) { t, user -> t to user }
        .flatMapLatest { (t, user) ->
            if (user != true || t == MyTab.Downloads) {
                kotlinx.coroutines.flow.flowOf(MyPage(t))
            } else if (t == MyTab.History) {
                // место с этой приставки новее ответа сервера — показываем и открываем его
                combine(history().state, progress.latest) { st, latest ->
                    MyPage(t, history = st.copy(items = st.items.map { h -> h.withLocal(latest[h.episode?.releaseId]) }))
                }
            } else {
                // убранное на другом экране исчезает сразу, без перезагрузки
                combine(pager(t).state, library.favorites, library.collections, progress.seen) { st, favs, cols, seen ->
                    val keep: (ReleaseDto) -> Boolean = when (val type = t.collection) {
                        null -> { r -> r.id in favs }
                        else -> { r -> cols[r.id] == type }
                    }
                    val flagNew = t == MyTab.Favorites || t == MyTab.Watching
                    MyPage(t, releases = PagedState(st.items.filter(keep).map { it.toMy(seen[it.id], flagNew) }, st.total, st.loading, st.error, st.end))
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, MyPage(_tab.value))

    init {
        // новое в избранном или коллекциях (♥ на релизе, вход): вкладки перечитаются при показе
        viewModelScope.launch {
            library.version.drop(1).collect {
                stale += MyTab.entries
                // в избранном другое — и значения фильтров могли поменяться
                if (_refs.value !is UiState.Loading) _refs.value = null
                if (_colRefs.value !is UiState.Loading) _colRefs.value = null
                refreshIfStale()
            }
        }
        // посмотрели что-то: в истории другое место, другая серия или новое аниме
        viewModelScope.launch {
            progress.changes.collect {
                stale += MyTab.History
                unsent = true
            }
        }
        // вышли — старые страницы не годятся. Только на выходе: при входе страницу уже создал [page],
        // и очистка оставляла на экране список, который никто не догружал
        viewModelScope.launch {
            signedIn.collect {
                if (it != false) return@collect
                pagers.clear()
                historyPager = null
            }
        }
    }

    fun select(t: MyTab) {
        if (_tab.value == t) return
        _tab.value = t
        saved[KEY_TAB] = t.name
        refreshIfStale()
    }

    fun setSort(s: FavoriteSort) {
        if (_sort.value == s) return
        _sort.value = s
        saved[KEY_SORT] = s.name
        pagers[MyTab.Favorites]?.reset()
    }

    fun setPeriod(p: HistoryPeriod?) {
        if (_period.value == p) return
        _period.value = p
        saved[KEY_PERIOD] = p?.name
        historyPager?.reset()
    }

    fun setStatus(st: HistoryStatus?) {
        if (_status.value == st) return
        _status.value = st
        saved[KEY_STATUS] = st?.name
        historyPager?.reset()
    }

    fun setFilter(f: FavoriteFilter) {
        if (_tab.value.collection != null) {
            if (_colFilter.value == f) return
            _colFilter.value = f
            saved[KEY_COL_FILTER] = ApiJson.encodeToString(FavoriteFilter.serializer(), f)
            MyTab.entries.filter { it.collection != null }.forEach { pagers[it]?.reset() }
            return
        }
        if (_filter.value == f) return
        _filter.value = f
        saved[KEY_FILTER] = ApiJson.encodeToString(FavoriteFilter.serializer(), f)
        pagers[MyTab.Favorites]?.reset()
    }

    /** Открыли «Фильтры»: значения из избранного или коллекций (4 коротких запроса), повторно — из памяти. */
    fun loadRefs(force: Boolean = false) {
        val collections = _tab.value.collection != null
        val target = if (collections) _colRefs else _refs
        val cur = target.value
        if (cur is UiState.Loading || (cur is UiState.Content && !force)) return
        target.value = UiState.Loading
        viewModelScope.launch {
            target.value = try {
                UiState.Content(if (collections) api.collectionRefs() else api.favoriteRefs())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                UiState.Error(e.message ?: e::class.simpleName.orEmpty())
            }
        }
    }

    fun loadMore() {
        val t = _tab.value
        if (t == MyTab.History) historyPager?.loadMore() else pagers[t]?.loadMore()
    }

    fun retry() {
        val t = _tab.value
        if (t == MyTab.History) historyPager?.retry() else pagers[t]?.retry()
    }

    /** Сеть вернулась, а вкладка — из сохранённого: перечитываем её тихо, остальные — когда их откроют. */
    fun retryIfOffline() {
        if (!_offline.value) return
        val t = _tab.value
        stale += MyTab.entries - t
        if (t == MyTab.History) historyPager?.refresh() else pagers[t]?.refresh()
    }

    /** Экран снова виден: свежий прогресс с сервера (не чаще раза в 2 мин) и перечитать устаревшее. */
    fun onShown() {
        viewModelScope.launch { runCatching { sync.pullRecent(force = false) } }
        viewModelScope.launch { runCatching { library.refreshIfNeeded() } }
        // показано давно (телевизор выключали): могли выйти новые серии
        if (fresh.stale()) { fresh.loaded(); stale += MyTab.entries }
        refreshIfStale()
    }

    private fun refreshIfStale() {
        val t = _tab.value
        if (t == MyTab.Downloads) return
        if (!stale.remove(t)) return
        if (t != MyTab.History) { pagers[t]?.reread(); return }
        rereading?.cancel()
        rereading = viewModelScope.launch {
            // только что вышли из плеера: сервер узнаёт о просмотре через секунду, раньше ответил бы старым
            if (unsent) {
                unsent = false
                delay(SENT_DELAY_MS)
                withTimeoutOrNull(SENT_WAIT_MS) { sync.flush() }
            }
            historyPager?.reread()
        }
    }

    private var rereading: Job? = null
    /** С последнего чтения истории что-то смотрели: серверу это ещё только отправляется. */
    private var unsent = false

    /** Список уже на экране — перечитываем тихо: с пустым экраном терялись и место, и фокус. */
    private fun <T> Pager<T>.reread() = if (state.value.items.isEmpty()) reset() else refresh()

    companion object {
        private const val PAGE = 30
        private const val SENT_DELAY_MS = 1_000L
        private const val SENT_WAIT_MS = 5_000L
        private const val KEY_TAB = "my_tab"
        private const val KEY_SORT = "my_sort"
        private const val KEY_FILTER = "my_filter"
        private const val KEY_PERIOD = "my_period"
        private const val KEY_STATUS = "my_status"
        private const val KEY_COL_FILTER = "my_col_filter"

        /**
         * Запись истории с местом [t] с этой приставки, если оно новее. Раньше после просмотра карточка
         * оставалась на старом месте: второе OK начинало серию оттуда и затирало прогресс.
         */
        fun HistoryItemDto.withLocal(t: LocalTimecode?): HistoryItemDto {
            val ep = episode ?: return this
            if (t == null || t.updatedAtMs <= (SyncRepository.parseMs(updatedAt) ?: 0L)) return this
            return copy(
                time = t.positionSec.toDouble(), isWatched = t.watched, episodeId = t.episodeId,
                episode = if (t.episodeId == episodeId) ep else ep.copy(
                    id = t.episodeId, name = t.episodeName, ordinal = t.episodeNumber.toDoubleOrNull() ?: ep.ordinal,
                    duration = t.durationSec.takeIf { it > 0 }, ending = null, preview = null,
                ),
            )
        }

        fun ReleaseDto.toMy(seen: ReleaseSeen?, flagNew: Boolean): MyRelease {
            val out = latestEpisode?.ordinal?.takeIf { it > 0 } ?: episodesTotal?.toDouble()
            val total = episodesTotal?.takeIf { it > 0 } ?: out?.toInt()
            val prog = if (seen != null && total != null && total > 0) (seen.watchedCount.toFloat() / total).coerceIn(0f, 1f) else null
            return MyRelease(this, seen?.lastNumber?.toInt(), prog, flagNew && hasNewEpisode(seen))
        }

        /** Вышел эпизод новее последнего просмотренного (бейдж «НОВАЯ СЕРИЯ», §4.3). */
        fun ReleaseDto.hasNewEpisode(seen: ReleaseSeen?): Boolean = seen?.lastNumber != null && NewEpisodes.hasNew(
            latestEpisode?.ordinal, SyncRepository.parseMs(latestEpisode?.publishedAt ?: freshAt), NewEpisodes.LastSeen(seen.lastNumber, seen.lastAt),
        )
    }
}
