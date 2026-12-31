package com.anilibertytv.box.feature.home

import com.anilibertytv.box.core.util.Freshness
import kotlinx.serialization.builtins.ListSerializer
import androidx.annotation.StringRes
import com.anilibertytv.box.R
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.anilibertytv.box.core.account.LibraryRepository
import com.anilibertytv.box.core.account.Session
import com.anilibertytv.box.feature.my.MyViewModel.Companion.hasNewEpisode
import com.anilibertytv.shared.account.CollectionType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOn
import com.anilibertytv.box.core.account.SessionRepository
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.distinctUntilChanged
import com.anilibertytv.box.core.ads.adAccount
import com.anilibertytv.box.core.account.SyncRepository
import com.anilibertytv.box.core.database.ProgressRepository
import com.anilibertytv.box.core.datastore.UiPrefs
import com.anilibertytv.box.core.datastore.HomeRow
import com.anilibertytv.box.core.util.UiState
import com.anilibertytv.box.core.util.isOnline
import com.anilibertytv.shared.ads.AdAccount
import com.anilibertytv.shared.api.AniLibertyApi
import com.anilibertytv.box.core.data.DiskCache
import com.anilibertytv.shared.account.AccountApi
import kotlinx.serialization.Serializable
import com.anilibertytv.shared.account.FavoriteSort
import com.anilibertytv.shared.model.FranchiseDto
import com.anilibertytv.shared.model.GenreDto
import com.anilibertytv.shared.model.PromotionDto
import com.anilibertytv.shared.model.ReleaseDto
import com.anilibertytv.shared.model.ScheduleItemDto
import com.anilibertytv.shared.model.VideoDto
import com.anilibertytv.shared.catalog.AnimeSeason
import com.anilibertytv.shared.catalog.seasonOngoing
import java.time.LocalDate
import com.anilibertytv.shared.progress.ContinueItem
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import javax.inject.Inject

/**
 * Слайд hero: релиз из промо или из «Новых эпизодов» и его фон, либо промо без релиза —
 * объявление проекта или реклама ([promo]), как в карусели сайта (§4.3, §7.6).
 */
data class HeroSlide(
    val release: ReleaseDto?,
    @StringRes val overline: Int,
    val backdrop: String?,
    val promo: PromotionDto? = null,
    /** Фон — баннер промо сайта: широкий кадр релиза его не заменяет. */
    val banner: Boolean = false,
) {
    /** id для «Смотреть» и «Подробнее»; у промо без релиза — null. */
    val releaseKey: String? get() = release?.let { r -> r.alias.ifEmpty { r.id.toString() } }
}

/** Данные главной из сети (§4.3). Ряды, которым нужен аккаунт, появятся на этапе 3. */
data class HomeData(
    val slides: List<HeroSlide>,
    val latest: List<ReleaseDto>,
    val today: List<ScheduleItemDto>,
    val recommended: List<ReleaseDto>,
    val videos: List<VideoDto> = emptyList(),
    /** «Аниме сезона»: онгоинги текущего сезона по рейтингу (§13 №2). */
    val season: List<ReleaseDto> = emptyList(),
    val seasonKey: SeasonKey? = null,
    /** «Франшизы» и «Жанры» (§4.3 п.9–10): случайные, как на сайте. */
    val franchises: List<FranchiseDto> = emptyList(),
    val genres: List<GenreDto> = emptyList(),
    /** Сеть недоступна, показана сохранённая главная (§4.1 п.4, §6.4). */
    val offline: Boolean = false,
)

/** Ответы сервера для главной — то, что лежит в кеше на диске (§6.4). */
@Serializable
data class HomeSnapshot(
    val promos: List<PromotionDto> = emptyList(),
    val latest: List<ReleaseDto> = emptyList(),
    val today: List<ScheduleItemDto> = emptyList(),
    val recommended: List<ReleaseDto> = emptyList(),
    val videos: List<VideoDto> = emptyList(),
    val season: List<ReleaseDto> = emptyList(),
    val franchises: List<FranchiseDto> = emptyList(),
    val genres: List<GenreDto> = emptyList(),
)

/** Сезон ряда «Аниме сезона»: [index] 0 — зима … 3 — осень. */
data class SeasonKey(val index: Int, val year: Int)

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val api: AniLibertyApi,
    private val progress: ProgressRepository,
    private val prefs: UiPrefs,
    private val session: SessionRepository,
    private val sync: SyncRepository,
    private val library: LibraryRepository,
    private val account: AccountApi,
    private val cache: DiskCache,
    private val coverStore: com.anilibertytv.box.core.data.CoverStore,
    private val franchiseCovers: com.anilibertytv.box.core.data.FranchiseCovers,
    private val releaseTexts: com.anilibertytv.box.core.data.ReleaseTexts,
    downloadLibrary: com.anilibertytv.box.core.prefetch.DownloadLibrary,
    @dagger.hilt.android.qualifiers.ApplicationContext private val context: android.content.Context,
) : ViewModel() {

    private val fresh = Freshness(Freshness.SHOWN_TTL_MS)

    /** Широкие фоновые кадры релизов: hero показывает их вместо кадра эпизода. */
    val covers: StateFlow<Map<Int, com.anilibertytv.box.core.data.CoverEntry>> = coverStore.covers

    /** Фокус задержался на релизе — узнать его широкий кадр (раз в неделю на релиз). */
    fun wantCover(releaseId: Int) = coverStore.request(releaseId)

    /** Вошёл ли зритель: подсказка о входе и подпись «на этом устройстве» — только гостю (§3.8). */
    val signedIn: StateFlow<Boolean> = session.session.map { it.isUser }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /** Последние просмотры аккаунта в «Продолжить просмотр» (в фоне, экран читает Room). */
    fun refreshAccount() {
        viewModelScope.launch { runCatching { sync.pullRecent(force = false) } }
        // ♥ и коллекции, поставленные с телефона: приложение живёт в памяти днями
        viewModelScope.launch { runCatching { library.refreshIfNeeded() } }
        viewModelScope.launch { session.refreshIfOld() }
        if (signedIn.value && System.currentTimeMillis() - favoritesAt > FAVORITES_EVERY_MS) loadFavorites()
    }

    private val _favoriteUpdates = MutableStateFlow<List<ReleaseDto>>(emptyList())

    /**
     * «Обновления в избранном» (§4.3 п.7, только с аккаунтом): избранное, где недавно вышли серии,
     * свежие сверху. Один запрос при входе и при возврате на главную, не чаще раза в 2 мин.
     */
    val favoriteUpdates: StateFlow<List<ReleaseDto>> = _favoriteUpdates.asStateFlow()
    private var favoritesAt = 0L

    private fun loadFavorites() {
        favoritesAt = System.currentTimeMillis()
        val who = session.viewer.value
        viewModelScope.launch {
            val serializer = ListSerializer(ReleaseDto.serializer())
            val list = try {
                account.favorites(1, FAVORITES_LIMIT, FavoriteSort.FreshDesc).data.also { if (session.still(who)) cache.write(UPDATES_KEY, serializer, it) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                favoritesAt = 0L // сеть вернётся — спросим сразу, не через 2 мин
                _favoriteUpdates.value.ifEmpty { cache.read(UPDATES_KEY, serializer)?.value } ?: return@launch
            }
            if (signedIn.value && session.still(who)) _favoriteUpdates.value = list
        }
    }


    private val _state = MutableStateFlow<UiState<HomeData>>(UiState.Loading)
    val state: StateFlow<UiState<HomeData>> = _state.asStateFlow()

    /** «Продолжить просмотр» на этом устройстве (§3.8): из локальных таймкодов, без сети. */
    val continueWatching: StateFlow<List<ContinueItem>> =
        progress.continueWatching.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Скачанное на приставку (§5.6): без интернета — первый ряд главной. */
    val downloads: StateFlow<List<com.anilibertytv.box.core.prefetch.DownloadGroup>> = downloadLibrary.groups
        // только скачанное целиком: проценты идущей загрузки главную не пересобирают
        .map { list -> list.filter { it.complete.isNotEmpty() }.map { it.copy(items = it.complete, bytes = 0) } }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Жанры и описания аниме из «Продолжить просмотр»: в таймкодах их нет. */
    val texts: StateFlow<Map<Int, com.anilibertytv.box.core.data.ReleaseText>> = releaseTexts.texts

    private fun learnTexts() {
        viewModelScope.launch { releaseTexts.learn(continueWatching.value.map { it.releaseId }) }
    }

    private val launch = MutableStateFlow(0)

    /**
     * «Вышли новые серии» (§4.3 п.4, только с аккаунтом): из «Новых эпизодов» — релизы в избранном
     * и в «Смотрю», где вышел эпизод новее просмотренного. Считается здесь, при смене данных, а не
     * на экране (§10.1).
     */
    val newEpisodes: StateFlow<List<ReleaseDto>> = combine(
        _state, signedIn, library.favorites, library.collections, progress.seen,
    ) { st, user, fav, col, seen ->
        val latest = (st as? UiState.Content)?.data?.latest
        if (!user || latest == null) emptyList()
        else latest.filter { r -> (r.id in fav || col[r.id] == CollectionType.Watching) && r.hasNewEpisode(seen[r.id]) }
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Подсказка о входе: гостю, со второго запуска, пока не скрыта (§3.8). */
    val loginHint: StateFlow<Boolean> = combine(launch, prefs.loginHintHidden, session.session) { n, hidden, s ->
        n >= 2 && !hidden && s is Session.Guest
    }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /** Промо как пришли с сервера: слайды пересобираются, когда меняют «Контентную рекламу» или объявления. */
    private var promos: List<PromotionDto> = emptyList()

    /** Видимые ряды главной в выбранном порядке (§7.5). */
    val rows: StateFlow<List<HomeRow>> = prefs.ui.map { u -> u.homeRows.filter { it.second }.map { it.first } }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, HomeRow.entries - HomeRow.Downloads)

    private suspend fun projectPromos() = prefs.ui.first().projectPromos

    /** Ответы, из которых собрана показанная главная. Объявлено до init: загрузка оттуда может дойти сюда сразу. */
    private var last = HomeSnapshot()

    init {
        viewModelScope.launch { launch.value = prefs.countLaunch() }
        load()
        viewModelScope.launch {
            continueWatching.map { list -> list.map { it.releaseId }.toSet() }.distinctUntilChanged().collect { learnTexts() }
        }
        viewModelScope.launch {
            signedIn.collect { user ->
                if (user) loadFavorites() else _favoriteUpdates.value = emptyList()
            }
        }
        viewModelScope.launch {
            combine(session.session.map { it.adAccount().withContentAds }, prefs.ui.map { it.projectPromos }) { a, b -> a to b }
                .distinctUntilChanged().drop(1).collect { (_, project) ->
                    val c = _state.value as? UiState.Content ?: return@collect
                    _state.value = UiState.Content(c.data.copy(slides = slides(promos, c.data.latest, session.session.value.adAccount(), project)))
                }
        }
    }

    fun hideLoginHint() {
        viewModelScope.launch { prefs.setLoginHintHidden(true) }
    }

    /**
     * Главная (§4.3, §6.4): сначала из кеша на диске (показ мгновенный), затем из сети. Свежий
     * кеш (до 10 мин) в сеть не ходит. Сеть не ответила — остаётся сохранённая главная с плашкой
     * «Нет соединения»; без кеша — экран ошибки.
     */
    fun load(force: Boolean = false) {
        if (_state.value !is UiState.Content) _state.value = UiState.Loading
        // сеть вернулась и тут же вернулись на экран — хватит одного запроса
        loading?.cancel()
        loading = viewModelScope.launch {
            val shown = (_state.value as? UiState.Content)?.data
            val saved = if (shown != null) null else cache.read(HOME_KEY, HomeSnapshot.serializer())
            if (saved != null && saved.value.latest.isNotEmpty()) {
                // свежий кеш в сеть не ходит, но без сети плашка «Нет соединения» нужна и ему
                // (жалоба с приставки: Wi-Fi выключен, а на главной ни слова)
                val offline = !isOnline(context)
                fresh.loaded(saved.savedAt)
                // сохранено вчера: «Сегодня в расписании» было бы вчерашним
                val snap = if (fresh.anotherDay()) saved.value.copy(today = emptyList()) else saved.value
                _state.value = UiState.Content(build(snap).copy(offline = offline))
                completeFranchises()
                // между закрытием и запуском наступила полночь: сохранённому и минуты нет, но день уже другой
                if (!force && saved.fresh(DiskCache.HOME_TTL_MS) && !fresh.anotherDay() && !offline) return@launch
            }
            try {
                // статус API выбирает зеркало; дальше ряды грузятся параллельно
                runCatching { api.appStatus() }
                val snap = fetch()
                if (snap.latest.isNotEmpty()) cache.write(HOME_KEY, HomeSnapshot.serializer(), snap)
                val built = build(snap)
                // тихое обновление в тот же день: «Рекомендуемые», «Франшизы» и «Жанры» сервер отдаёт
                // случайные, и карточки менялись бы под рукой
                val data = if (shown == null || fresh.anotherDay()) built else built.copy(
                    recommended = shown.recommended.ifEmpty { built.recommended },
                    franchises = shown.franchises.ifEmpty { built.franchises }, genres = shown.genres.ifEmpty { built.genres },
                )
                fresh.loaded()
                _state.value = if (data.latest.isEmpty() && data.slides.isEmpty()) UiState.Empty else UiState.Content(data)
                completeFranchises()
                learnNext()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val now = _state.value as? UiState.Content
                _state.value = if (now != null) UiState.Content(now.data.copy(offline = true, today = if (fresh.anotherDay()) emptyList() else now.data.today))
                else UiState.Error(e.message ?: e::class.simpleName.orEmpty())
            }
        }
    }

    /** Досмотрели последнюю вышедшую серию, а теперь есть следующая: «Продолжить просмотр» снова её покажет. */
    private fun learnNext() {
        viewModelScope.launch {
            runCatching {
                val ids = progress.waitingNext(System.currentTimeMillis() - WAIT_NEXT_MS)
                if (ids.isNotEmpty()) progress.learnNext(api.episodeNumbers(ids))
            }
        }
    }

    private var loading: Job? = null
    private var covering: Job? = null

    /** Ряд «Франшизы»: у франшиз без своей картинки — кадр одной из частей. */
    private fun completeFranchises() {
        val list = (_state.value as? UiState.Content)?.data?.franchises.orEmpty()
        covering?.cancel()
        if (list.isEmpty()) return
        covering = viewModelScope.launch {
            franchiseCovers.complete(list).collect { full ->
                _state.update { s ->
                    // за это время главная могла обновиться, и франшизы в ней уже другие
                    if (s is UiState.Content && s.data.franchises.map { it.id } == full.map { it.id }) UiState.Content(s.data.copy(franchises = full)) else s
                }
            }
        }
    }

    /** «Повторить» или сеть вернулась: и главная, и ряды аккаунта. */
    fun retry() {
        load(force = true)
        refreshAccount()
        learnTexts()
    }

    /** Главная снова на экране: была без сети или показана давно — перечитываем. */
    fun onShown() {
        refreshAccount()
        learnTexts()
        if ((_state.value as? UiState.Content)?.data?.offline == true || fresh.stale()) load(force = true)
    }

    /** Один из рядов не ответил — остаётся показанный: иначе при тихом обновлении он исчезал бы под рукой. */
    private suspend fun fetch(): HomeSnapshot = coroutineScope {
        val old = if (fresh.anotherDay()) last.copy(today = emptyList()) else last
        val promo = async { runCatching { api.promotions() }.getOrDefault(old.promos) }
        val latest = async { api.latestReleases(20) }
        val today = async { runCatching { api.scheduleNow().today }.getOrDefault(old.today) }
        val rec = async { runCatching { api.recommended(limit = 14) }.getOrDefault(old.recommended) }
        val videos = async { runCatching { api.videos(12) }.getOrDefault(old.videos) }
        val now = LocalDate.now()
        val season = async {
            runCatching { api.seasonOngoing(now.year, now.monthValue, limit = 20) }.getOrDefault(old.season)
        }
        val franchises = async { runCatching { api.randomFranchises(12) }.getOrDefault(old.franchises) }
        val genres = async { runCatching { api.randomGenres(12) }.getOrDefault(old.genres) }
        HomeSnapshot(
            promo.await(), latest.await(), today.await(), rec.await(), videos.await(), season.await(),
            franchises.await(), genres.await(),
        )
    }

    /** Подпись ряда — по самим аниме: в начале сезона и из сохранённого показан ещё прошлый. */
    private fun seasonKey(list: List<ReleaseDto>): SeasonKey? = list.firstNotNullOfOrNull { r ->
        val season = AnimeSeason.entries.firstOrNull { it.value == r.season?.value } ?: return@firstNotNullOfOrNull null
        r.year?.let { SeasonKey(season.ordinal, it) }
    }

    private suspend fun build(s: HomeSnapshot): HomeData {
        last = s
        promos = s.promos
        return HomeData(
            slides(s.promos, s.latest, account = session.session.value.adAccount(), projectPromos = projectPromos()),
            s.latest, s.today, s.recommended,
            videos = s.videos,
            season = s.season,
            seasonKey = seasonKey(s.season),
            franchises = s.franchises,
            genres = s.genres,
        )
    }

    /** Рекламный слайд на экране: показ отмечаем один раз за запуск, как сайт (§7.6). */
    fun promoShown(p: PromotionDto) {
        if (!p.isAd || !reportedViews.add(p.id)) return
        viewModelScope.launch { runCatching { api.registerPromotionEvent(AniLibertyApi.PROMOTION_VIEW, p.id) } }
    }

    /** Открыли ссылку рекламного слайда (QR). */
    fun promoOpened(p: PromotionDto) {
        if (!p.isAd) return
        viewModelScope.launch { runCatching { api.registerPromotionEvent(AniLibertyApi.PROMOTION_CLICK, p.id) } }
    }

    companion object {
        private val reportedViews = mutableSetOf<String>()
        private const val FAVORITES_LIMIT = 20
        /** Главная в [DiskCache]: из неё же берёт аниме заставка без сети. */
        const val HOME_KEY = "home"
        /** «Обновления в избранном» без сети; стирается при выходе из аккаунта. */
        private const val UPDATES_KEY = DiskCache.MY_PREFIX + "updates"
        private const val FAVORITES_EVERY_MS = 2 * 60_000L
        /** Дольше полугода новую серию не ждём. */
        private const val WAIT_NEXT_MS = 180L * 24 * 60 * 60_000

        /**
         * Слайды hero — все промо в порядке сайта: с релизом, объявления проекта и реклама. Реклама —
         * если её разрешает аккаунт (`is_with_content_ads`; гостю — всегда), §7.6. Если промо меньше 6,
         * добавляем свежие эпизоды. Без повторов релизов.
         */
        fun slides(promo: List<PromotionDto>, latest: List<ReleaseDto>, account: AdAccount = AdAccount(), projectPromos: Boolean = true): List<HeroSlide> {
            val out = mutableListOf<HeroSlide>()
            val ids = mutableSetOf<Int>()
            promo.forEach { p ->
                val r = p.release
                when {
                    r != null -> if (ids.add(r.id)) out += HeroSlide(r, R.string.home_over_recommended, p.image?.best() ?: backdropOf(r), banner = p.image?.best() != null)
                    p.isAd && !account.withContentAds -> Unit
                    // «Объявления AniLiberty в баннере» выключены; реклама — только по разделу «Реклама»
                    !p.isAd && !projectPromos -> Unit
                    p.image?.best() != null -> out += HeroSlide(null, if (p.isAd) R.string.ad_title else R.string.home_over_project, p.image?.best(), p)
                }
            }
            latest.forEach { r -> if (out.size < 6 && ids.add(r.id)) out += HeroSlide(r, R.string.home_over_new_episode, backdropOf(r)) }
            return out
        }

        /** Фон: кадр последнего эпизода, иначе растянутая миниатюра постера (§4.3, §8). */
        fun backdropOf(r: ReleaseDto): String? =
            r.latestEpisode?.preview?.best() ?: r.episodes.lastOrNull()?.preview?.best() ?: r.poster?.small()
    }
}
