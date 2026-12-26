package com.anilibertytv.box.feature.release

import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import com.anilibertytv.box.core.util.Freshness
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.anilibertytv.box.core.account.LibraryRepository
import com.anilibertytv.box.core.account.SessionRepository
import com.anilibertytv.box.core.account.SyncRepository
import com.anilibertytv.box.core.database.ProgressRepository
import com.anilibertytv.shared.account.CollectionType
import com.anilibertytv.box.core.util.UiState
import com.anilibertytv.box.navigation.ReleaseRoute
import com.anilibertytv.shared.api.AniLibertyApi
import com.anilibertytv.shared.model.FranchiseDto
import com.anilibertytv.shared.model.ReleaseDto
import com.anilibertytv.shared.player.PlaybackRules
import com.anilibertytv.shared.progress.LocalTimecode
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject
import com.anilibertytv.box.core.data.ContentRepository
import com.anilibertytv.shared.team.TeamDirectory

data class ReleaseData(
    val release: ReleaseDto,
    val franchise: FranchiseDto?,
    val similar: List<ReleaseDto>,
    /** Команда AniLiberty — для карточки участника; null, если не загрузилась. */
    val team: TeamDirectory? = null,
    /** Сеть недоступна, показана сохранённая страница (§6.4). */
    val offline: Boolean = false,
)

/** Страница релиза в кеше на диске (§6.4): релиз, франшиза и «Похожие». */
@kotlinx.serialization.Serializable
data class ReleaseSnapshot(
    val release: ReleaseDto,
    val franchise: FranchiseDto? = null,
    val similar: List<ReleaseDto> = emptyList(),
)

/** ♥, коллекция и своя оценка; для гостя кнопки ведут ко входу. */
data class ReleaseAccount(
    val signedIn: Boolean = false,
    val favorite: Boolean = false,
    val favorites: Int = 0,
    val collection: CollectionType? = null,
    val rating: Int? = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ReleaseViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val api: AniLibertyApi,
    private val progress: ProgressRepository,
    private val content: ContentRepository,
    private val library: LibraryRepository,
    private val sync: SyncRepository,
    private val session: SessionRepository,
    private val cache: com.anilibertytv.box.core.data.DiskCache,
    private val warmup: com.anilibertytv.box.core.prefetch.PlaybackWarmup,
    private val covers: com.anilibertytv.box.core.data.CoverStore,
    private val ads: com.anilibertytv.box.core.ads.AdsRepository,
    private val downloader: com.anilibertytv.box.core.prefetch.EpisodeDownloader,
    @dagger.hilt.android.qualifiers.ApplicationContext private val context: android.content.Context,
) : ViewModel() {
    private val idOrAlias = savedState.toRoute<ReleaseRoute>().idOrAlias

    private val _state = MutableStateFlow<UiState<ReleaseData>>(UiState.Loading)
    val state: StateFlow<UiState<ReleaseData>> = _state.asStateFlow()

    private var loading: Job? = null

    private val ownRating = MutableStateFlow<Int?>(null)

    /** Оценка на сервере и номер последнего нажатия: ответ, который шёл дольше, новую оценку не меняет. */
    @Volatile private var savedRating: Int? = null
    @Volatile private var ratingPress = 0

    /**
     * Было ли ♥ до первого нажатия на этой странице: от него считаем, на сколько поправить счётчик
     * сайта. null — не нажимали: в счётчике зритель уже учтён.
     */
    @Volatile private var favBefore: Boolean? = null

    /** Оценка или прогресс из аккаунта не пришли (не было сети): спросим вместе со страницей. */
    @Volatile private var accountMissed = false

    /** Прогресс эпизодов этого релиза на устройстве: episodeId → таймкод. */
    val timecodes: StateFlow<Map<String, LocalTimecode>> = _state
        .filterIsInstance<UiState.Content<ReleaseData>>()
        .map { it.data.release.id }
        .flatMapLatest { id -> if (id > 0) progress.release(id) else emptyFlow() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    private val fresh = Freshness(com.anilibertytv.box.core.data.DiskCache.RELEASE_TTL_MS)

    private val accountFresh = Freshness(SyncRepository.PULL_INTERVAL_MS)

    /** Страница на экране: под плеером она остаётся жить, но готовить старт уже не должна. */
    private val visible = MutableStateFlow(false)

    /**
     * Страница снова на экране: показана давно (телевизор выключали) — могла выйти новая серия,
     * а за это время аниме могли смотреть с телефона: прогресс, оценка и ♥ — из аккаунта.
     */
    fun onShown() {
        visible.value = true
        if (fresh.stale()) load(force = true)
        if (accountMissed || accountFresh.stale()) {
            onAccount()
            viewModelScope.launch { runCatching { library.refreshIfNeeded() } }
        }
    }

    /** Открыли плеер или ушли дальше: «быстрый старт» больше не нужен, интернет — плееру. */
    fun onHidden() {
        visible.value = false
        warmup.stop()
    }

    private val releaseId: Int get() = (_state.value as? UiState.Content)?.data?.release?.id ?: 0

    /** Аккаунт на странице релиза: ♥, коллекция, своя оценка (§4.5, §7.3). */
    val account: StateFlow<ReleaseAccount> = combine(
        session.session, library.favorites, library.collections, _state, ownRating,
    ) { s, favs, cols, st, rating ->
        val r = (st as? UiState.Content)?.data?.release
        val id = r?.id ?: 0
        val fav = id in favs
        // счётчик с сервера уже учитывает зрителя, если ♥ стояло до нажатия
        val base = r?.favorites ?: 0
        val count = when {
            favBefore == null || favBefore == fav -> base
            fav -> base + 1
            else -> (base - 1).coerceAtLeast(0)
        }
        ReleaseAccount(signedIn = s.isUser, favorite = fav, favorites = count, collection = cols[id], rating = rating)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, ReleaseAccount())

    init {
        load()
        // реклама (§7.6): пока читают описание, проверяем, есть ли она (не чаще раза в 30 мин)
        ads.probeSoon()
        // широкий кадр релиза — и для главной: там списки его не отдают
        viewModelScope.launch {
            _state.filterIsInstance<UiState.Content<ReleaseData>>().collect { covers.remember(it.data.release) }
        }
        // вышла серия после досмотренной — аниме возвращается в «Продолжить просмотр»
        viewModelScope.launch {
            _state.filterIsInstance<UiState.Content<ReleaseData>>().map { it.data.release }.distinctUntilChanged().collect { progress.learnNext(listOf(it)) }
        }
        // быстрый старт (§14 п.2): серия главной кнопки готовится, пока зритель читает описание. Только пока
        // страница на экране: плеер пишет место каждые 5 с, и на каждую запись серия качалась заново
        viewModelScope.launch {
            combine(_state.filterIsInstance<UiState.Content<ReleaseData>>().map { it.data.release }, timecodes, visible) { r, tcs, shown -> if (shown) playTarget(r, tcs) else null }
                .distinctUntilChanged()
                .collect { t -> if (t != null && visible.value) warmup.warm(t.first, t.second) }
        }
        // вошли уже на странице: подтягиваем оценку и прогресс
        viewModelScope.launch { session.onSignedIn.collect { onAccount() } }
    }

    /** Что включит главная кнопка страницы — как в ReleaseScreen: «Продолжить», следующая, последняя вышедшая или первая. */
    private fun playTarget(r: ReleaseDto, tcs: Map<String, LocalTimecode>): Pair<com.anilibertytv.shared.model.EpisodeDto, Int>? {
        if (r.isBlockedByGeo || r.isBlockedByCopyrights) return null
        val playable = r.episodes.filter { it.hasHls }
        val cont = com.anilibertytv.shared.progress.ContinueWatching.forRelease(tcs.values.toList(), r.id, r.episodes)
        val ep = cont?.let { c -> playable.firstOrNull { it.id == c.episodeId } } 
            ?: com.anilibertytv.shared.progress.ContinueWatching.upToDate(tcs.values.toList(), r)?.takeIf { it.hasHls }
            ?: playable.firstOrNull() ?: return null
        return ep to if (cont != null && !cont.isNext && cont.episodeId == ep.id) cont.positionSec else 0
    }

    private fun onAccount() {
        val r = (_state.value as? UiState.Content)?.data?.release ?: return
        if (!session.session.value.isUser) return
        accountMissed = false
        accountFresh.loaded()
        val press = ratingPress
        viewModelScope.launch {
            runCatching { library.rating(r.id) }
                .onSuccess { if (press == ratingPress) { savedRating = it; ownRating.value = it } }
                .onFailure { accountMissed = true }
        }
        viewModelScope.launch { runCatching { sync.pullRelease(r) }.onFailure { accountMissed = true } }
    }

    fun toggleFavorite() {
        val id = releaseId.takeIf { it > 0 } ?: return
        if (favBefore == null) favBefore = id in library.favorites.value
        library.launch { toggleFavorite(id) }
    }

    fun setCollection(type: CollectionType?) {
        val id = releaseId.takeIf { it > 0 } ?: return
        library.launch { setCollection(id, type) }
    }

    fun setRating(score: Int?) {
        val id = releaseId.takeIf { it > 0 } ?: return
        val press = ++ratingPress
        ownRating.value = score
        library.launch {
            try {
                // сервер возвращает итоговую оценку; не верим ему, если ответ пустой
                val saved = setRating(id, score) ?: score
                savedRating = saved
                if (press == ratingPress) ownRating.value = saved
            } catch (e: Exception) {
                if (press == ratingPress) ownRating.value = savedRating
                throw e
            }
        }
    }

    // ── меню эпизода (§4.4): на устройстве сразу, в аккаунт — через SyncRepository ──

    fun setWatched(ep: com.anilibertytv.shared.model.EpisodeDto, watched: Boolean) {
        val r = (_state.value as? UiState.Content)?.data?.release ?: return
        viewModelScope.launch { progress.setWatched(r, ep, watched) }
    }

    fun removeEpisode(ep: com.anilibertytv.shared.model.EpisodeDto) {
        viewModelScope.launch { progress.delete(ep.id) }
    }

    fun resetProgress() {
        val id = releaseId.takeIf { it > 0 } ?: return
        viewModelScope.launch { progress.resetRelease(id) }
    }

    /** Страницу ещё не открывали, но аниме смотрели (с главного экрана ТВ): без сети показываем то, что сохранил плеер. */
    private suspend fun fromPlayer(): ReleaseData? =
        withContext(Dispatchers.IO) { downloader.store.page(idOrAlias) }?.let { ReleaseData(it.release, it.franchise, it.similar, null) }
            ?: cache.read(com.anilibertytv.box.core.data.DiskCache.PLAYER_PREFIX + idOrAlias, ReleaseDto.serializer())
            ?.let { ReleaseData(it.value.copy(episodes = PlaybackRules.ordered(it.value.episodes)), null, emptyList(), null) }

    /**
     * Релиз (§4.4, §6.4): сначала из кеша на диске, затем из сети; свежий кеш (до 30 мин) в сеть
     * не ходит. Без сети остаётся сохранённая страница с плашкой «Нет соединения».
     */
    fun load(force: Boolean = false) {
        if (_state.value !is UiState.Content) _state.value = UiState.Loading
        // новый запрос важнее прежнего: тот мог зависнуть без сети и упасть позже — уже после удачного ответа
        loading?.cancel()
        loading = viewModelScope.launch {
            val key = com.anilibertytv.box.core.data.DiskCache.RELEASE_PREFIX + idOrAlias
            if (_state.value !is UiState.Content) {
                val saved = cache.read(key, ReleaseSnapshot.serializer())
                if (saved != null) {
                    val team = runCatching { content.team() }.getOrNull()
                    // свежий кеш в сеть не ходит, но без сети плашка «Нет соединения» нужна и ему — как на главной
                    val offline = !com.anilibertytv.box.core.util.isOnline(context)
                    _state.value = UiState.Content(ReleaseData(saved.value.release, saved.value.franchise, saved.value.similar, team, offline = offline))
                    fresh.loaded(saved.savedAt)
                    onAccount()
                    if (!force && !offline && saved.fresh(com.anilibertytv.box.core.data.DiskCache.RELEASE_TTL_MS)) return@launch
                }
            }
            try {
                val r = api.release(idOrAlias)
                // не пришла только часть страницы — оставляем прежнюю, а не убираем ряд с экрана и из кеша
                val before = (_state.value as? UiState.Content)?.data
                val data = coroutineScope {
                    val fr = async { runCatching { api.franchisesOf(r.id).firstOrNull() }.getOrElse { before?.franchise } }
                    val sim = async { runCatching { api.recommended(r.id, 12) }.getOrElse { before?.similar.orEmpty() } }
                    val team = async { runCatching { content.team() }.getOrElse { before?.team } }
                    // участники обычно приходят с релизом; если нет — отдельным запросом
                    val members = async { r.members.ifEmpty { runCatching { api.releaseMembers(r.id) }.getOrElse { before?.release?.members.orEmpty() } } }
                    val sorted = r.copy(episodes = PlaybackRules.ordered(r.episodes), members = members.await())
                    ReleaseData(sorted, fr.await(), sim.await().filter { it.id != r.id }, team.await())
                }
                cache.write(key, ReleaseSnapshot.serializer(), ReleaseSnapshot(data.release, data.franchise, data.similar).also { page -> viewModelScope.launch { downloader.refreshPage(page) } })
                val first = _state.value !is UiState.Content
                favBefore = null // свежий счётчик уже с учётом нажатий
                fresh.loaded()
                _state.value = UiState.Content(data)
                if (first || accountMissed) onAccount()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val shown = (_state.value as? UiState.Content)?.data ?: fromPlayer()
                _state.value = if (shown != null) UiState.Content(shown.copy(offline = true))
                else UiState.Error(e.message ?: e::class.simpleName.orEmpty())
            }
        }
    }
}
