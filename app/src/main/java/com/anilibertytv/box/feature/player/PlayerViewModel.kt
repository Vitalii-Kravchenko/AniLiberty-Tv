package com.anilibertytv.box.feature.player

import android.os.SystemClock
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.withContext
import com.anilibertytv.box.core.util.Freshness
import com.anilibertytv.box.core.diag.FrameCounter
import com.anilibertytv.box.core.util.DeviceProfile
import com.anilibertytv.box.core.util.isMetered
import com.anilibertytv.box.core.util.isOnline
import android.content.res.Resources
import androidx.annotation.StringRes
import com.anilibertytv.box.R
import android.content.Context
import androidx.annotation.OptIn
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceUtil
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsDataSourceFactory
import androidx.media3.exoplayer.hls.HlsMediaSource
import com.anilibertytv.box.core.data.Cached
import com.anilibertytv.box.core.data.DiskCache
import com.anilibertytv.box.feature.release.ReleaseSnapshot
import com.anilibertytv.box.core.player.PlaybackQuality
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import com.anilibertytv.box.core.prefetch.EpisodePrefetcher
import com.anilibertytv.box.core.prefetch.EpisodeStore
import com.anilibertytv.box.core.prefetch.PlaySession
import com.anilibertytv.box.core.prefetch.PrefetchProgress
import com.anilibertytv.shared.prefetch.HlsPlaylist
import com.anilibertytv.shared.prefetch.PrefetchRules
import androidx.media3.session.MediaSession
import androidx.navigation.toRoute
import com.anilibertytv.box.BuildConfig
import com.anilibertytv.box.core.ads.AdsRepository
import com.anilibertytv.box.core.diag.AppLog
import com.anilibertytv.box.core.account.SyncRepository
import com.anilibertytv.box.core.database.ProgressRepository
import com.anilibertytv.box.feature.player.ads.ExoAdPlayer
import com.anilibertytv.shared.ads.AdOutcome
import com.anilibertytv.shared.ads.AdRules
import com.anilibertytv.shared.ads.AdSession
import com.anilibertytv.shared.ads.AdState
import com.anilibertytv.shared.model.AdMarkingDto
import com.anilibertytv.box.core.datastore.PlayerSettings
import com.anilibertytv.box.core.datastore.SkipMode
import com.anilibertytv.box.core.datastore.UiPrefs
import com.anilibertytv.box.core.designsystem.AppMotion
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import com.anilibertytv.box.navigation.PlayerRoute
import com.anilibertytv.shared.api.AniLibertyApi
import com.anilibertytv.shared.api.ApiConfig
import com.anilibertytv.shared.image.ImageUrlResolver
import com.anilibertytv.shared.model.EpisodeDto
import com.anilibertytv.shared.model.ReleaseDto
import com.anilibertytv.shared.catalog.NextSeason
import com.anilibertytv.shared.player.PlaybackRules
import com.anilibertytv.shared.player.PlaybackRules.Segment
import com.anilibertytv.shared.player.Quality
import com.anilibertytv.shared.progress.ContinueWatching
import com.anilibertytv.shared.progress.LocalTimecode
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.async
import okhttp3.OkHttpClient
import javax.inject.Inject
import kotlin.math.abs
import kotlin.math.ceil

/** Формат кадра (§5.2). */
enum class FrameMode(@StringRes val label: Int) { Fit(R.string.frame_fit), Fill(R.string.frame_fill), Stretch(R.string.frame_stretch) }

/** Скорости, как на сайте (§5.2). */
val Speeds = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)

/** Что мешает смотреть: показывается вместо видео. */
sealed interface Problem {
    data class Load(val message: String) : Problem
    /** [offline] — сети нет совсем: говорим об этом, а не о «недоступном эпизоде». */
    data class Playback(val message: String, val offline: Boolean = false) : Problem
    /** У эпизода нет своего HLS — только внешний плеер на сайте (§10, «Другие источники видео»). */
    data object ExternalOnly : Problem
}

data class PlayerUi(
    val release: ReleaseDto? = null,
    val episodes: List<EpisodeDto> = emptyList(),
    val episode: EpisodeDto? = null,
    val qualities: List<Quality> = emptyList(),
    /** Выбрано пользователем; null — «Авто». */
    val quality: Quality? = null,
    /** Что играет на самом деле. */
    val playing: Quality? = null,
    /** Качество, в котором эта серия уже целиком на приставке. */
    val onDisk: Quality? = null,
    val speed: Float = 1f,
    val frame: FrameMode = FrameMode.Fit,
    /** Диалог «Продолжить с …»: позиция в секундах. */
    val resumeAsk: Int? = null,
    val problem: Problem? = null,
    /** Последний эпизод досмотрен: экран «Сезон просмотрен». */
    val finished: Boolean = false,
    val similar: List<ReleaseDto> = emptyList(),
    /** Следующая часть франшизы с вышедшими сериями: «Смотреть дальше» после последней серии. */
    val nextSeason: ReleaseDto? = null,
    val timecodes: Map<String, LocalTimecode> = emptyMap(),
    val settings: PlayerSettings = PlayerSettings(),
    val toast: String? = null,
) {
    val loading: Boolean get() = release == null && problem == null
    val next: EpisodeDto? get() = episode?.let { e -> PlaybackRules.next(episodes, e.id) }?.takeIf { it.hasHls }
    val previous: EpisodeDto? get() = episode?.let { e -> PlaybackRules.previous(episodes, e.id) }?.takeIf { it.hasHls }
}

/** Реклама перед эпизодом (§7.6): состояние показа и маркировка текущего объявления. */
data class AdUi(
    val state: AdState = AdState(active = true, loading = true),
    val marking: AdMarkingDto? = null,
)

/** Положение воспроизведения, обновляется 4 раза в секунду. */
data class Tick(
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    /** Буфер плеера. У скачанной вручную серии (§5.6) его, как и [cachedMs], не показываем: из сети ничего не грузится. */
    val bufferedMs: Long = 0,
    /** Текущая серия на диске до этого места (§5.5). */
    val cachedMs: Long = 0,
    /** Следующая серия скачана: «Загружено · начнётся сразу». */
    val nextReady: Boolean = false,
    val isPlaying: Boolean = false,
    val buffering: Boolean = true,
    /** Перемотка/скраббинг: куда переместимся (ещё не применено). */
    val targetMs: Long? = null,
    val segment: Segment? = null,
    /** Показать карточку «Следующий эпизод». */
    val nextCard: Boolean = false,
) {
    val shownMs: Long get() = targetMs ?: positionMs
}

/**
 * Через сколько после последнего ←/→ перемотка со скрытым меню применяется сама. Было 0,6 с: кадр над полосой
 * пропадал раньше, чем его успевали рассмотреть (жалоба с приставки).
 */
internal const val SEEK_APPLY_MS = 1_500L

/**
 * Плеер (PLAN §5): ExoPlayer с HLS через общий OkHttp, локальные таймкоды, пропуск OP/ED,
 * следующий эпизод, восстановление после ошибок. Плеер освобождается в onStop и
 * создаётся заново в onStart с той же позиции (§5.4).
 */
@OptIn(UnstableApi::class)
@HiltViewModel
class PlayerViewModel @Inject constructor(
    private val savedState: SavedStateHandle,
    @ApplicationContext private val context: Context,
    private val api: AniLibertyApi,
    private val progress: ProgressRepository,
    private val prefs: UiPrefs,
    private val ads: AdsRepository,
    private val sync: SyncRepository,
    okHttp: OkHttpClient,
    private val log: AppLog,
    private val prefetcher: EpisodePrefetcher,
    private val episodeStore: EpisodeStore,
    private val disk: DiskCache,
    private val motion: AppMotion,
    internal val frames: FrameCounter,
    private val maker: PreviewMaker,
) : ViewModel() {
    private val route = savedState.toRoute<PlayerRoute>()

    private val _ui = MutableStateFlow(PlayerUi())
    val ui: StateFlow<PlayerUi> = _ui.asStateFlow()

    private val _tick = MutableStateFlow(Tick())
    val tick: StateFlow<Tick> = _tick.asStateFlow()

    private val _player = MutableStateFlow<ExoPlayer?>(null)
    val player: StateFlow<ExoPlayer?> = _player.asStateFlow()

    private var session: MediaSession? = null

    private val _ad = MutableStateFlow<AdUi?>(null)
    /** Идёт реклама: экран показывает её вместо плеера. */
    val ad: StateFlow<AdUi?> = _ad.asStateFlow()

    private val _adPlayer = MutableStateFlow<ExoPlayer?>(null)
    val adPlayer: StateFlow<ExoPlayer?> = _adPlayer.asStateFlow()

    private var adSession: AdSession? = null
    private var adJob: Job? = null

    /** Эпизод ждёт рекламу: что запустить после неё (и заново после сворачивания). */
    private data class PendingStart(val ep: EpisodeDto, val quality: Quality, val positionMs: Long, val playWhenReady: Boolean)
    private var pending: PendingStart? = null

    // видео не кладём в http-кеш картинок и API: общий пул соединений, но без Cache
    // молчит 10 с — соединение мёртвое или сервер завис: быстрее повторить, чем ждать обычные 20
    private val dataSource = OkHttpDataSource.Factory(okHttp.newBuilder().cache(null).readTimeout(VIDEO_SILENT_SEC, TimeUnit.SECONDS).build())
        .setUserAgent(ApiConfig.userAgent(BuildConfig.VERSION_NAME))
    // серия читается с диска, если «Серии заранее» её уже скачали (§5.5); реклама — всегда из сети
    private val mediaSourceFactory = HlsMediaSource.Factory(videoSource()).setAllowChunklessPreparation(true)

    private fun videoSource(): HlsDataSourceFactory {
        val video = episodeStore.playerSource(dataSource)
        return HlsDataSourceFactory { type ->
            if (type == C.DATA_TYPE_MANIFEST) episodeStore.playlistSource(dataSource.createDataSource()) else video.createDataSource()
        }
    }

    /** Докуда серия на диске и готова ли следующая (§5.5 п.6). */
    val prefetch: StateFlow<PrefetchProgress> = prefetcher.progress

    private var stopped = false
    /** Когда вернулись в приложение (монотонно); 0 — не уходили. Для журнала. */
    private var startedAt = 0L
    private var resumeAfterStartMs: Long = 0
    private var playAfterStart = true

    /** Давно ли свернули: через пару минут место в аккаунте могло стать новее. */
    private val away = Freshness(SyncRepository.PULL_INTERVAL_MS)
    private val stuck = StuckWatch()
    /** Ушли с экрана плеера: он остановлен насовсем ([onLeaving]). */
    private var left = false
    private var tickJob: Job? = null
    private var seekJob: Job? = null
    private var lastSaveMs = 0L
    private var savedWatched = false
    private data class SavedPlace(val episodeId: String, val sec: Int, val watched: Boolean, val durationKnown: Boolean)
    private var savedPlace: SavedPlace? = null
    private var retries = 0
    /**
     * Повтор после сбоя, пока ждёт своей паузы (до 4 с). Свернули приложение, вышли или сменили серию —
     * отменяется: раньше плеер создавался заново уже в фоне и играл оттуда, а новую серию сменяла прежняя.
     */
    private var retryJob: Job? = null
    private val rebuffers = ArrayDeque<Long>()
    private var lastRebufferMs = 0L
    private var lastSeekAtMs = 0L
    private var hadPlayed = false
    private var slowHintShown = false
    private val skippedSegments = mutableSetOf<Segment>()
    private var nextDismissed = false

    /**
     * Туннельный режим (эксперимент, §14 п.5): декодер выводит кадры прямо на экран, звук и видео
     * синхронизирует сама приставка. Включается, только если декодеры его умеют, — иначе обычный путь.
     * У каждого плеера свой выбор дорожек: делить его между экземплярами ExoPlayer нельзя.
     */
    private var trackSelector: DefaultTrackSelector? = null

    private val _preview = MutableStateFlow<ImageBitmap?>(null)
    /** Кадр над полосой при перемотке (§14.1 п.8); null — не показываем. */
    val preview: StateFlow<ImageBitmap?> = _preview.asStateFlow()
    private var previews: SeekPreviews? = null
    private var previewsOf: String? = null
    private val memMb = DeviceProfile.of(context).totalMemMb

    /** Объявлен до init: без сети сохранённая серия может открыться прямо оттуда. */
    private val listener = PlayerListener()

    /** Кто начал смотреть: место пишется в его историю, даже если сессию закроют посреди серии. */
    private var viewer: Int? = null

    init {
        viewModelScope.launch { _tick.map { it.targetMs }.distinctUntilChanged().collect { previews?.aim(it) } }
        // миниатюры готовятся, пока плеер есть: свернули или идёт реклама — декодер отпускаем
        viewModelScope.launch {
            combine(_ui.map { it.episode to it.settings.seekPreview }.distinctUntilChanged(), motion.mode, _player) { (ep, pref), mode, p ->
                Triple(ep, SeekPreviewRule.enabled(pref, memMb, mode), p != null)
            }.distinctUntilChanged().collect { (ep, enabled, playing) -> previewsFor(ep.takeIf { enabled }, playing) }
        }
        viewModelScope.launch {
            prefs.player.collect { s ->
                _ui.update { it.copy(settings = s, speed = s.speed) }
                trackSelector?.let { t ->
                    if (t.parameters.tunnelingEnabled != s.tunneling) {
                        t.parameters = t.buildUponParameters().setTunnelingEnabled(s.tunneling).build()
                    }
                }
            }
        }
        load()
    }

    fun load(retry: Boolean = false) {
        // повтор: экран ошибки остаётся, пока идёт попытка (раньше он пропадал на мгновение,
        // и вернувшаяся ошибка оставалась без фокуса — пульт не работал, только Назад)
        if (!retry) _ui.update { it.copy(problem = null) }
        viewModelScope.launch {
            try {
                val settings = prefs.playerNow()
                val r = release()
                val episodes = PlaybackRules.ordered(r.episodes)
                if (viewer == null) viewer = progress.viewer()
                val before = route.episodeId?.let { progress.get(it) }
                if (isOnline(context)) sync.beforePlay(r)
                val tcs = progress.release(r.id).first()
                _ui.update {
                    it.copy(
                        release = r, episodes = episodes, timecodes = tcs, settings = settings, speed = settings.speed, quality = settings.quality, problem = null,
                        frame = if (settings.fillScreen) FrameMode.Fill else FrameMode.Fit,
                    )
                }
                viewModelScope.launch { progress.release(r.id).collect { m -> _ui.update { it.copy(timecodes = m) } } }

                // система закрыла приложение в фоне и теперь восстановила экран: серия и место — те, на
                // которых свернули, а не те, с которых плеер когда-то открыли
                val here = episodes.firstOrNull { it.id == savedState.get<String>(AT_EPISODE) }
                if (here != null) {
                    // место новее — досмотрели на сайте или с карточки главного экрана
                    val newer = tcs[here.id]?.takeIf { it.updatedAtMs > (savedState.get<Long>(AT_TIME) ?: 0) }?.positionSec
                    val sec = newer ?: savedState.get<Int>(AT_SEC)?.takeIf { it >= 0 }
                    open(here, sec, ask = true, play = savedState.get<Boolean>(AT_PLAYING) != false)
                    return@launch
                }

                // карточка главного экрана ТВ обновляется с опозданием, а нажать её могут сразу после
                // Home: точное место знает приставка, старое затёрло бы прогресс
                val card = route.fromTvHome && route.startSec > 0
                val place = route.episodeId?.let { tcs[it] }
                // серию смотрели с телефона: место, с которым открыли плеер, уже старое
                val moved = place != null && place != before
                // серию с карточки уже досмотрели — включаем ту, что идёт за ней
                val finished = (card || moved && route.startSec > 0) && place?.watched == true
                val cont = if (route.episodeId == null || finished) ContinueWatching.forRelease(tcs.values.toList(), r.id, episodes) else null
                // «Смотреть» со слайда и с главного экрана ТВ: досмотрено всё, что вышло, — последняя серия, а не первая
                val again = if (route.episodeId == null && cont == null) ContinueWatching.upToDate(tcs.values.toList(), r) else null
                val ep = episodes.firstOrNull { it.id == (cont?.episodeId ?: again?.id ?: route.episodeId) }
                    ?: episodes.firstOrNull { it.hasHls }
                    ?: episodes.firstOrNull()
                if (ep == null) {
                    _ui.update { it.copy(problem = Problem.Load(context.getString(R.string.player_no_episodes))) }
                    return@launch
                }
                val start = when {
                    route.fromBeginning -> 0
                    finished -> cont?.positionSec
                    card -> place?.positionSec?.takeIf { it > 0 } ?: route.startSec
                    route.startSec >= 0 -> if (moved && place != null) place.positionSec else route.startSec
                    cont?.isNext == true || again != null -> 0
                    else -> null
                }
                open(ep, start, ask = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(problem = Problem.Load(e.message ?: e::class.simpleName.orEmpty())) }
            }
        }
    }

    /**
     * Аниме: из сети, без неё — сохранённое. Раньше плеер спрашивал только сервер, и серия, которая
     * целиком лежит на диске, без интернета не открывалась (проверка обновления на эмуляторе, 48.2d).
     */
    private suspend fun release(): ReleaseDto {
        val key = DiskCache.PLAYER_PREFIX + route.release
        suspend fun saved(): ReleaseDto? = listOfNotNull(
            disk.read(key, ReleaseDto.serializer()),
            disk.read(DiskCache.RELEASE_PREFIX + route.release, ReleaseSnapshot.serializer())?.let { Cached(it.value.release, it.savedAt) },
        ).maxByOrNull { it.savedAt }?.value ?: withContext(Dispatchers.IO) { episodeStore.downloads.page(route.release)?.release }
        if (!isOnline(context)) saved()?.let { return it }
        return try {
            api.release(route.release).also { r -> viewModelScope.launch { disk.write(key, ReleaseDto.serializer(), r) } }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            saved() ?: throw e
        }
    }

    /**
     * Открыть эпизод. [startSec] = null — по правилам §5.2: таймкод есть → диалог «Продолжить с …»
     * (или тихо с этого места, если [ask] = false), иначе с начала. [play] = false — открыть на паузе.
     * [done] — прежнюю серию досмотрели.
     */
    private fun open(ep: EpisodeDto, startSec: Int?, ask: Boolean, play: Boolean = true, done: Boolean = false) {
        val prev = _ui.value.episode
        if (prev != null && prev.id != ep.id) { saveNow(ended = done); sync.flushSoon() }
        adJob?.cancel()
        pending = null
        skippedSegments.clear()
        nextDismissed = false
        savedWatched = false
        retries = 0
        rebuffers.clear()
        hadPlayed = false
        _tick.value = Tick()
        // последняя серия: заранее узнаём, есть ли следующий сезон, чтобы к концу кнопка уже была
        if (PlaybackRules.next(_ui.value.episodes, ep.id) == null) findNextSeason()

        if (!ep.hasHls) {
            releasePlayer()
            _ui.update { it.copy(episode = ep, problem = Problem.ExternalOnly, resumeAsk = null, finished = false) }
            return
        }
        val tc = _ui.value.timecodes[ep.id]
        val decision = if (startSec != null) PlaybackRules.Start.Ask(startSec).takeIf { startSec > 0 } ?: PlaybackRules.Start.FromBeginning
        else PlaybackRules.start(tc?.positionSec, tc?.durationSec ?: ep.duration ?: 0, tc?.watched == true, ep.ending)
        val (posSec, askNow) = when (decision) {
            PlaybackRules.Start.FromBeginning -> 0 to false
            is PlaybackRules.Start.Ask -> decision.positionSec to (startSec == null && ask)
        }
        val quality = pickQuality(ep)
        _ui.update {
            it.copy(
                episode = ep, qualities = Quality.available(ep), playing = quality, onDisk = onDisk(ep),
                resumeAsk = if (askNow) posSec else null, problem = null, finished = false,
            )
        }
        resumeAfterStartMs = posSec * 1000L
        playAfterStart = play && !askNow
        startContent(PendingStart(ep, quality ?: return, posSec * 1000L, playWhenReady = play && !askNow))
    }

    /** Эпизод запускается после рекламы, если она положена по правилу сайта (§7.6). */
    private fun startContent(start: PendingStart) {
        adJob?.cancel()
        retryJob?.cancel()
        pending = start
        // прежний эпизод больше не играет и не пишет таймкод, пока решаем про рекламу.
        // Сначала stop(): пустой список у подготовленного плеера — это STATE_ENDED, и раньше
        // смена эпизода выглядела как «эпизод досмотрен»: новый отмечался просмотренным, а
        // автопереход включал следующий за ним (или экран «Сезон просмотрен» на последнем)
        _player.value?.let { it.pause(); it.stop(); it.clearMediaItems() }
        if (stopped) return
        adJob = viewModelScope.launch {
            showAdIfNeeded(start.ep)
            // на «Продолжить с …» могли ответить, пока решали про рекламу ([answerResume])
            val ready = pending?.takeIf { it.ep.id == start.ep.id } ?: return@launch
            pending = null
            if (!stopped) prepare(ready.ep, ready.quality, ready.positionMs, ready.playWhenReady)
        }
    }

    private suspend fun showAdIfNeeded(ep: EpisodeDto): AdOutcome {
        // проверка заранее ещё идёт — её итог («роликов нет» → час без рекламы) решит, нужен ли показ
        // без сети ролику взяться неоткуда: серия с диска идёт сразу, без экрана «Реклама загружается»
        if (!isOnline(context)) return AdOutcome.None
        ads.awaitProbe()
        if (!ads.shouldWatch()) return AdOutcome.None
        // одновременно работает один декодер: основной плеер освобождаем на время рекламы
        releasePlayer()
        _ad.value = AdUi()
        val marks = viewModelScope.async { ads.markings() }
        try {
            val dm = context.resources.displayMetrics
            val s = ads.newSession(viewModelScope, _ui.value.release?.alias, dm.widthPixels, dm.heightPixels) {
                ExoAdPlayer(context, dataSource) { p -> _adPlayer.value = p }
            }
            adSession = s
            val follow = viewModelScope.launch {
                s.state.collect { st ->
                    if (st.active) {
                        val m = st.id?.let { id -> if (marks.isCompleted) marks.await()[id] else null }
                        _ad.value = AdUi(st, m)
                    }
                }
            }
            // маркировка могла прийти позже начала ролика
            viewModelScope.launch {
                val m = marks.await()
                _ad.update { a -> a?.copy(marking = a.state.id?.let { m[it] }) }
            }
            val outcome = try { s.run() } finally { follow.cancel() }
            if (AdRules.countsAsWatched(outcome)) ads.markWatched()
            // ни один ролик не пошёл и это не «Продолжить без рекламы» (у него нет кода) — пауза
            if (outcome == AdOutcome.Failed && s.finalCode != null && !s.started) ads.markNoFill()
            logAd(outcome, s.finalCode, s.trace)
            return outcome
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log.w("ads", "реклама не запустилась: ${e.message ?: e::class.simpleName}")
            return AdOutcome.Failed
        } finally {
            adSession = null
            _ad.value = null
            _adPlayer.value = null
        }
    }

    /**
     * В журнал ошибок — почему реклама не показалась (§6.8): по нему из отчёта видно, какая сеть
     * не ответила или ответила пусто. Показ и «Продолжить без рекламы» без ошибок не пишем.
     */
    private fun logAd(outcome: AdOutcome, code: Int?, trace: List<String>) {
        if (outcome == AdOutcome.Completed || outcome == AdOutcome.Skipped || outcome == AdOutcome.Aborted) return
        if (outcome == AdOutcome.Failed && code == null && trace.isEmpty()) return
        val why = trace.joinToString("; ").ifEmpty { "без подробностей" }
        // 303 — «объявлений нет» после цепочки сетей: обычный ответ, не ошибка приложения
        if (outcome == AdOutcome.Failed && code == VAST_NO_ADS) {
            log.i("ads", "рекламы нет (код $code), серия без рекламы: $why")
            return
        }
        log.w("ads", "реклама не показана (${outcome.name}${code?.let { ", код $it" } ?: ""}): $why")
    }

    private fun onDisk(ep: EpisodeDto?): Quality? = ep?.let { episodeStore.completeHeight(it.id) }?.let { h -> Quality.entries.firstOrNull { it.height == h } }

    private fun pickQuality(ep: EpisodeDto): Quality? {
        val offline = !isOnline(context)
        val onDisk = if (offline) episodeStore.offlineHeight(ep.id) else episodeStore.completeHeight(ep.id)
        return PlaybackQuality.pick(ep, _ui.value.quality, onDisk, offline, ::autoQuality)
    }

    /**
     * «Авто» уже снизило качество из-за остановок ([onRebuffer]): следующие серии идут в нём же, а не
     * начинают снова с 1080p. До выбора качества вручную или выхода из плеера.
     */
    @Volatile private var autoCap: Quality? = null

    private fun autoQuality(): Quality {
        val q = PlaybackQuality.auto(context)
        return autoCap?.takeIf { it.height < q.height } ?: q
    }

    /**
     * Буфер (§5.2): 15–40 с вперёд и 10 с назад для «← 10 с». На слабой приставке (§1.6 п.5)
     * не больше 30 с и 32 МБ: 1080p с запасом, а памяти под интерфейс остаётся больше.
     */
    private fun loadControl(): DefaultLoadControl {
        val weak = DeviceProfile.of(context).weak
        return DefaultLoadControl.Builder()
            .setBufferDurationsMs(PrefetchRules.PLAYER_LOADS_BELOW_MS.toInt(), if (weak) 30_000 else 40_000, 2_500, 5_000)
            .setBackBuffer(10_000, false)
            .apply { if (weak) setTargetBufferBytes(32 * 1024 * 1024).setPrioritizeTimeOverSizeThresholds(true) }
            .build()
    }

    private fun ensurePlayer(): ExoPlayer {
        _player.value?.let { return it }
        val selector = DefaultTrackSelector(context).apply {
            parameters = buildUponParameters().setTunnelingEnabled(_ui.value.settings.tunneling).build()
        }
        trackSelector = selector
        val p = ExoPlayer.Builder(context)
            .setRenderersFactory(DefaultRenderersFactory(context).setEnableDecoderFallback(true))
            .setLoadControl(loadControl())
            .setTrackSelector(selector)
            .setMediaSourceFactory(mediaSourceFactory)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(10_000)
            .build()
        p.addListener(listener)
        session = runCatching { MediaSession.Builder(context, p).setId("player-${System.nanoTime()}").build() }.getOrNull()
        _player.value = p
        startTicks()
        return p
    }

    private fun prepare(ep: EpisodeDto, q: Quality, positionMs: Long, playWhenReady: Boolean) {
        if (left) return
        val url = q.url(ep) ?: return
        val r = _ui.value.release
        val item = MediaItem.Builder()
            .setUri(url)
            .setMimeType(MimeTypes.APPLICATION_M3U8)
            .setMediaId(ep.id)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(r?.name?.main)
                    .setSubtitle(episodeTitle(context.resources, ep))
                    .setArtworkUri(ImageUrlResolver.resolve(ep.preview?.best() ?: r?.poster?.best())?.let(android.net.Uri::parse))
                    .build(),
            )
            .build()
        if (r != null) {
            val s = _ui.value.settings
            fun skips(e: EpisodeDto?): List<LongRange> = if (e == null) emptyList() else listOfNotNull(
                e.opening.takeIf { s.skipOpening != SkipMode.Manual }?.toMs(),
                e.ending.takeIf { s.skipEnding != SkipMode.Manual }?.toMs(),
            )
            val next = PlaybackRules.next(_ui.value.episodes, ep.id)?.takeIf { it.hasHls }
            prefetcher.begin(PlaySession(r, ep, next, q, skips(ep), skips(next), nextQuality = { next?.let(::pickQuality) }, owner = this, startMs = positionMs))
        }
        val p = ensurePlayer()
        if (p.currentMediaItem != null && p.currentMediaItem?.mediaId != ep.id) stuck.reset()
        p.setMediaItem(item, positionMs)
        p.setPlaybackSpeed(_ui.value.speed)
        p.playWhenReady = playWhenReady
        p.prepare()
    }

    private inner class PlayerListener : Player.Listener {
        /** «Продолжить с …» на экране, а нажали ▶ пульта или сказали «включи»: это тот же ответ «Продолжить». */
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (!playWhenReady || _ui.value.resumeAsk == null) return
            playAfterStart = true
            _ui.update { it.copy(resumeAsk = null) }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            progress.watching.value = isPlaying
            if (isPlaying) {
                hadPlayed = true
                retries = 0
            } else {
                saveNow()
                // пауза: прогресс сразу уходит в аккаунт (§5.3)
                sync.flushSoon()
            }
        }

        override fun onPlaybackStateChanged(state: Int) {
            when (state) {
                Player.STATE_BUFFERING -> onRebuffer()
                Player.STATE_ENDED -> onEnded()
                else -> Unit
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            // сбой случился, пока выходили: повтор включил бы серию уже после выхода
            if (left) return
            val p = _player.value ?: return
            val ep = _ui.value.episode ?: return
            val q = _ui.value.playing ?: return
            val pos = p.currentPosition
            // Wi-Fi выключен или кабель вынут — повторять нечего: раньше вместо объяснения больше 20 с
            // крутилось кольцо на чёрном. Сеть вернётся — серия продолжится сама ([ProblemScreen])
            val offline = error.errorCode / 1000 == PlaybackException.ERROR_CODE_IO_UNSPECIFIED / 1000 && !isOnline(context)
            // сеть есть, но сбоит: 3 повтора с паузой 1, 2, 4 с с сохранённой позицией (§5.2)
            val again = retries < 3 && !offline
            val what = "${route.release} · эпизод ${ep.number} · ${q.label}: ${error.errorCodeName}"
            // зрителю в журнал — только сбой, который остановил серию: повтор обычно помогает, а
            // пропавший Wi-Fi — не ошибка приложения
            if (again) log.w("player", "$what (повтор ${retries + 1})") else if (offline) log.w("player", "$what (нет сети)") else log.e("player", what)
            if (again) {
                val wait = 1000L shl retries
                retries++
                retryJob?.cancel()
                retryJob = viewModelScope.launch {
                    delay(wait)
                    // за эту паузу могли перемотать или поставить на паузу
                    val now = _player.value
                    prepare(ep, q, now?.currentPosition ?: pos, playWhenReady = now?.playWhenReady ?: true)
                }
            } else {
                saveNow()
                // смотрели в другом качестве, а серия лежит на приставке: идёт она, а не экран ошибки
                val disk = onDisk(ep)?.takeIf { it != q && it in _ui.value.qualities }
                if (disk != null) {
                    retries = 0
                    switchTo(ep, disk)
                    toast(context.getString(if (offline) R.string.player_offline_to_disk else R.string.player_failed_to_disk, disk.label))
                    return
                }
                _ui.update { it.copy(problem = Problem.Playback(error.errorCodeName, offline)) }
            }
        }
    }

    /** Две остановки на буферизацию за 30 с: «Авто» снижает качество, при ручном — подсказка (§5.2). */
    private fun onRebuffer() {
        val now = System.currentTimeMillis()
        if (!hadPlayed || now - lastSeekAtMs < 2_000) return
        rebuffers.addLast(now)
        lastRebufferMs = now
        while (rebuffers.isNotEmpty() && now - rebuffers.first() > 30_000) rebuffers.removeFirst()
        if (rebuffers.size < 2) return
        rebuffers.clear()
        val ui = _ui.value
        val ep = ui.episode ?: return
        val lower = ui.qualities.firstOrNull { q -> ui.playing != null && q.height < ui.playing.height }
        if (ui.quality == null && lower != null) {
            autoCap = lower
            switchTo(ep, lower)
            toast(context.getString(R.string.player_quality_lowered, lower.label))
        } else if (!slowHintShown && lower != null) {
            slowHintShown = true
            toast(context.getString(R.string.player_slow_hint))
        }
    }

    /** Плеер сейчас играет именно выбранный эпизод (а не прежний, пока готовится новый). */
    private fun playsCurrent(p: Player? = _player.value): Boolean =
        p != null && pending == null && p.currentMediaItem?.mediaId != null && p.currentMediaItem?.mediaId == _ui.value.episode?.id

    private fun onEnded() {
        val ui = _ui.value
        if (!playsCurrent()) return
        // мотали на последних секундах, а серия успела кончиться: переходим, куда просили, а не к следующей
        if (seekJob?.isActive == true && _tick.value.targetMs != null) { commitSeek(); return }
        saveNow(ended = true)
        val next = ui.next
        when {
            next != null && ui.settings.autoNext && !nextDismissed -> playNext()
            next != null -> _tick.update { it.copy(nextCard = true) }
            else -> {
                _ui.update { it.copy(finished = true) }
                findNextSeason()
                val id = ui.release?.id ?: return
                if (ui.similar.isEmpty()) viewModelScope.launch {
                    val sim = runCatching { api.recommended(id, 8) }.getOrDefault(emptyList()).filter { it.id != id }
                    _ui.update { it.copy(similar = sim) }
                }
            }
        }
    }

    private var nextSeasonJob: kotlinx.coroutines.Job? = null

    /**
     * Следующая часть франшизы, если в ней уже есть серии (§5.2). Ответ нужен один раз на релиз;
     * сеть моргнула — спросим ещё раз, когда серия кончится.
     */
    private fun findNextSeason() {
        val r = _ui.value.release ?: return
        if (nextSeasonJob != null) return
        nextSeasonJob = viewModelScope.launch {
            try {
                val id = NextSeason.after(api.franchisesOf(r.id), r.id) ?: return@launch
                val next = api.release(id.toString())
                if (next.episodes.any { it.hasHls }) _ui.update { it.copy(nextSeason = next) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                nextSeasonJob = null
            }
        }
    }

    private fun startTicks() {
        tickJob?.cancel()
        tickJob = viewModelScope.launch {
            while (isActive) {
                val p = _player.value ?: break
                // пока готовится новый эпизод, у плеера ещё позиция прежнего: её не показываем и не сохраняем
                if (!playsCurrent(p)) {
                    _tick.update { it.copy(buffering = true, isPlaying = false, nextCard = false, segment = null) }
                    delay(250)
                    continue
                }
                val ui = _ui.value
                val ep = ui.episode
                val pos = p.currentPosition
                val dur = p.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: ((ep?.duration ?: 0) * 1000L)
                val segment = ep?.let { PlaybackRules.segmentAt(pos / 1000.0, it.opening, it.ending) }
                    ?.takeIf { it !in skippedSegments }
                val before = if (ui.settings.autoNext) ceil(ui.settings.nextCountdownSec * ui.speed).toInt() else PlaybackRules.NEXT_CARD_BEFORE_END_SEC
                val nextFrom = PlaybackRules.nextCardFrom((dur / 1000).toInt(), ep?.ending, before) * 1000L -
                    // место проверяем раз в 250 мс: с запасом отсчёт — ровно 5, 10 или 15 с, полосе не приходится спешить
                    (if (ui.settings.autoNext) (300 * ui.speed).toLong() else 0L)
                val showNext = ui.next != null && !nextDismissed && dur > 0 && pos >= nextFrom && ui.resumeAsk == null
                prefetcher.progress(pos, dur, (p.bufferedPosition - pos).coerceAtLeast(0), p.isPlaying, p.playWhenReady, p.isLoading)
                val pf = prefetcher.progress.value
                // серию докачали или удалили, пока она играет
                val disk = onDisk(ep)
                if (disk != ui.onDisk) _ui.update { if (it.episode?.id == ep?.id) it.copy(onDisk = disk) else it }
                val saved = episodeStore.downloads.plays(ep?.id, ui.playing?.height)
                _tick.update {
                    it.copy(
                        positionMs = pos, durationMs = dur, bufferedMs = if (saved) 0 else p.bufferedPosition,
                        cachedMs = if (!saved && pf.episodeId == ep?.id) pf.cachedToMs else 0, nextReady = pf.nextReady,
                        isPlaying = p.isPlaying, buffering = p.playbackState == Player.STATE_BUFFERING || p.playbackState == Player.STATE_IDLE,
                        segment = segment, nextCard = showNext || (it.nextCard && p.playbackState == Player.STATE_ENDED),
                    )
                }
                if (unstick(p, pos, dur)) return@launch
                if (segment != null && p.isPlaying) {
                    val mode = if (segment == Segment.Opening) ui.settings.skipOpening else ui.settings.skipEnding
                    if (mode == SkipMode.Instant) skip()
                }
                if (p.isPlaying) {
                    val now = System.currentTimeMillis()
                    val watchedNow = dur > 0 && PlaybackRules.isWatched((pos / 1000).toInt(), (dur / 1000).toInt(), ep?.ending)
                    // часы приставки могли перевести назад — ждать, пока они догонят, не будем
                    if (abs(now - lastSaveMs) >= 5_000 || (watchedNow && !savedWatched)) saveNow()
                }
                delay(250)
            }
        }
    }

    /**
     * Кольцо крутится, а ждать нечего ([StuckWatch]). Ответ true — плеер создан заново, и этот отсчёт кончился.
     * То же, если плеер остановила система («Домой», голосовой помощник): сам он не продолжит и по ▶.
     */
    private fun unstick(p: ExoPlayer, pos: Long, dur: Long): Boolean {
        val ui = _ui.value
        val ep = ui.episode ?: return false
        val q = ui.playing ?: return false
        val state = p.playbackState
        if (state == Player.STATE_READY || state == Player.STATE_ENDED) stuck.reset()
        val idle = state == Player.STATE_IDLE && retryJob?.isActive != true
        val full = state == Player.STATE_BUFFERING && StuckWatch.enough(pos, p.bufferedPosition, dur, ui.speed)
        // экран переключает частоту — кадра нет по делу
        val waits = (idle || full) && !left && ui.problem == null && !ui.finished && !AppScreen.changing.value
        val c = p.videoDecoderCounters?.also { it.ensureUpdated() }
        val work = c?.run { queuedInputBufferCount + renderedOutputBufferCount + skippedOutputBufferCount + droppedBufferCount } ?: 0
        val step = stuck.check(waits, SystemClock.elapsedRealtime(), work.toLong())
        if (step == StuckWatch.Step.None) return false
        log.w(
            "player",
            "серия встала при готовых данных (${if (idle) "остановлена" else "ждёт кадр"}, ${step.name}): место ${pos / 1000} с, запас ${(p.bufferedPosition - pos) / 1000} с, " +
                "${if (p.playWhenReady) "играет" else "пауза"}, загрузка ${p.isLoading}, с диска ${episodeStore.downloads.plays(ep.id, q.height)}, " +
                "видео ${p.videoFormat?.sampleMimeType} ${p.videoSize.width}×${p.videoSize.height}, " +
                "декодер: вход ${c?.queuedInputBufferCount}, показано ${c?.renderedOutputBufferCount}, пропущено ${c?.skippedOutputBufferCount}, запусков ${c?.decoderInitCount}, " +
                "после возвращения ${if (startedAt == 0L) "—" else "${(SystemClock.elapsedRealtime() - startedAt) / 1000} с"}",
        )
        lastSeekAtMs = System.currentTimeMillis()
        if (step == StuckWatch.Step.Seek) {
            // перемотку в ту же миллисекунду плеер пропускает
            p.seekTo(if (pos > 0) pos - 1 else 1)
            if (idle) p.prepare()
            return false
        }
        val play = p.playWhenReady || HoldWhileDark.held
        releasePlayer()
        prepare(ep, q, pos, play)
        return true
    }

    // ---------- действия из интерфейса ----------

    fun togglePlay() {
        val p = _player.value ?: return
        if (p.playbackState == Player.STATE_ENDED) {
            p.seekTo(0); p.play(); return
        }
        if (PlaybackRules.togglePauses(p.isPlaying, p.playWhenReady, hadPlayed, p.playbackState == Player.STATE_BUFFERING)) p.pause() else p.play()
    }

    fun play() { _player.value?.play() }
    fun pause() { _player.value?.pause() }

    /** Перемотка со скрытым интерфейсом: копим шаги и применяем через [SEEK_APPLY_MS] после последнего нажатия; OK — сразу. */
    fun seekBy(deltaSec: Int) {
        val p = _player.value ?: return
        val t = _tick.value
        val dur = t.durationMs.takeIf { it > 0 } ?: Long.MAX_VALUE
        val target = ((t.targetMs ?: p.currentPosition) + deltaSec * 1000L).coerceIn(0, (dur - 1_000).coerceAtLeast(0))
        _tick.update { it.copy(targetMs = target) }
        seekJob?.cancel()
        seekJob = viewModelScope.launch {
            delay(SEEK_APPLY_MS)
            commitSeek()
        }
    }

    /** Скраббинг на полосе: двигаем отметку без перехода; OK — [commitSeek]. */
    fun scrubBy(deltaSec: Int) {
        val p = _player.value ?: return
        seekJob?.cancel()
        val t = _tick.value
        val dur = t.durationMs.takeIf { it > 0 } ?: Long.MAX_VALUE
        val target = ((t.targetMs ?: p.currentPosition) + deltaSec * 1000L).coerceIn(0, (dur - 1_000).coerceAtLeast(0))
        _tick.update { it.copy(targetMs = target) }
    }

    fun commitSeek() {
        seekJob?.cancel()
        val target = _tick.value.targetMs ?: return
        lastSeekAtMs = System.currentTimeMillis()
        _player.value?.seekTo(target)
        // назад за начало отрезка — кнопка «Пропустить» снова доступна
        skippedSegments.clear()
        _tick.update { it.copy(targetMs = null, positionMs = target) }
    }

    fun cancelScrub() {
        seekJob?.cancel()
        _tick.update { it.copy(targetMs = null) }
    }

    fun skip() {
        val ep = _ui.value.episode ?: return
        val seg = _tick.value.segment ?: return
        val to = PlaybackRules.skipTarget(seg, ep.opening, ep.ending) ?: return
        skippedSegments += seg
        lastSeekAtMs = System.currentTimeMillis()
        _player.value?.seekTo(to * 1000L)
        _tick.update { it.copy(segment = null) }
    }

    /** «Продолжить с …» или «Сначала». */
    fun answerResume(fromStart: Boolean) {
        val p = _player.value
        _ui.update { it.copy(resumeAsk = null) }
        playAfterStart = true
        // плеера ещё нет: серия ждёт решения про рекламу и иначе осталась бы на паузе и не с того места
        pending = pending?.let { it.copy(positionMs = if (fromStart) 0 else it.positionMs, playWhenReady = true) }
        if (fromStart) {
            resumeAfterStartMs = 0
            p?.seekTo(0)
        }
        p?.play()
    }

    /**
     * [card] — серия, которую предлагала карточка: отсчёт кончается вместе с серией, и плеер мог уже
     * сам перейти к ней — тогда второй переход проскочил бы через одну. Карточка на экране — серию досмотрели.
     */
    fun playNext(card: String? = null) {
        val next = _ui.value.next ?: return
        if (card != null && card != next.id) return
        open(next, startSec = null, ask = false, done = _tick.value.nextCard)
    }

    fun playPrevious() {
        val prev = _ui.value.previous ?: return
        open(prev, startSec = null, ask = false)
    }

    fun playEpisode(ep: EpisodeDto) {
        if (ep.id == _ui.value.episode?.id) return
        open(ep, startSec = null, ask = true)
    }

    fun restartRelease() {
        val first = _ui.value.episodes.firstOrNull { it.hasHls } ?: return
        open(first, startSec = 0, ask = false)
    }

    fun dismissNext() {
        nextDismissed = true
        _tick.update { it.copy(nextCard = false) }
    }

    fun setQuality(q: Quality?) {
        val ep = _ui.value.episode ?: return
        // без сети другое качество взять неоткуда: раньше вместо серии крутилось кольцо и открывался экран ошибки
        if (!isOnline(context) && q != null && q != _ui.value.playing && q.height != episodeStore.offlineHeight(ep.id)) {
            toast(context.getString(R.string.player_quality_offline, q.label))
            return
        }
        autoCap = null
        _ui.update { it.copy(quality = q) }
        viewModelScope.launch { prefs.setQuality(q) }
        // «Авто»: серия на приставке — играет она, как и при запуске
        val actual = pickQuality(ep) ?: return
        if (actual != _ui.value.playing && (isOnline(context) || actual.height == episodeStore.offlineHeight(ep.id))) switchTo(ep, actual)
    }

    /** Смена качества без потери места (§5.2): новый MediaItem + та же позиция. */
    private fun switchTo(ep: EpisodeDto, q: Quality) {
        val p = _player.value
        val pos = p?.currentPosition ?: resumeAfterStartMs
        val play = p?.playWhenReady ?: true
        _ui.update { it.copy(playing = q, problem = null) }
        retryJob?.cancel()
        lastSeekAtMs = System.currentTimeMillis()
        if (!stopped) prepare(ep, q, pos, play)
    }

    fun setSpeed(v: Float) {
        _ui.update { it.copy(speed = v) }
        _player.value?.setPlaybackSpeed(v)
        viewModelScope.launch { prefs.setSpeed(v) }
    }

    fun setFrame(f: FrameMode) = _ui.update { it.copy(frame = f) }

    /** «Повторить» на экране ошибки. */
    fun retry() {
        val ui = _ui.value
        val ep = ui.episode
        if (ep == null || ui.problem is Problem.Load) { load(retry = true); return }
        retries = 0
        _ui.update { it.copy(problem = null) }
        val pos = _player.value?.currentPosition ?: resumeAfterStartMs
        prepare(ep, ui.playing ?: pickQuality(ep) ?: return, pos, true)
    }

    /** Другое качество с экрана ошибки. */
    fun failedQuality(q: Quality) {
        val ep = _ui.value.episode ?: return
        retries = 0
        autoCap = null
        _ui.update { it.copy(quality = q) }
        switchTo(ep, q)
    }

    fun logInfo(message: String) = log.i("player", message)

    fun clearToast() = _ui.update { it.copy(toast = null) }

    // ---------- реклама (пульт) ----------

    fun adSkip() { adSession?.skip() }
    fun adPause() { adSession?.pause() }
    fun adResume() { adSession?.resume() }
    fun adTogglePause() { if (_ad.value?.state?.paused == true) adResume() else adPause() }

    /** «Продолжить без рекламы». */
    fun adDismiss() { adSession?.dismiss() }
    private fun toast(text: String) = _ui.update { it.copy(toast = text) }

    // ---------- жизненный цикл (§5.4) ----------

    fun onStart() {
        if (!stopped) return
        stopped = false
        startedAt = SystemClock.elapsedRealtime()
        prefetcher.resume()
        // свернули во время рекламы: эпизод ещё не запущен — реклама заново, как на сайте
        pending?.let { startContent(it); return }
        val ui = _ui.value
        val ep = ui.episode ?: return
        if (ui.problem != null || ui.finished) return
        ui.playing ?: return
        if (!away.stale()) { playAgain(ep); return }
        // телевизор был выключен: эту серию могли досмотреть с телефона
        val leftAt = savedState.get<Long>(AT_TIME) ?: 0
        viewModelScope.launch {
            ui.release?.let { sync.beforePlay(it, SyncRepository.WAKE_WAIT_MS) }
            val newer = progress.get(ep.id)?.takeIf { it.updatedAtMs > leftAt }?.positionSec
            val now = _ui.value
            if (_player.value != null || now.episode?.id != ep.id) return@launch
            // на вопрос «Продолжить с …» ответили, пока ждали: ответ важнее
            if (newer != null && now.resumeAsk == ui.resumeAsk) {
                resumeAfterStartMs = newer * 1000L
                if (now.resumeAsk != null) _ui.update { it.copy(resumeAsk = newer) }
            }
            if (!stopped) playAgain(ep)
        }
    }

    private fun playAgain(ep: EpisodeDto) {
        // загрузка после возвращения — не остановка из-за медленной сети: качество за неё не снижаем
        lastSeekAtMs = System.currentTimeMillis()
        prepare(ep, _ui.value.playing ?: return, resumeAfterStartMs, playWhenReady = playAfterStart && _ui.value.resumeAsk == null)
    }

    /**
     * Выход из плеера (Назад, «К релизу»). Звук и картинка останавливаются сразу, а не после
     * анимации перехода: раньше видео играло под гаснущим экраном. stop() отпускает декодеры
     * на потоке плеера, поэтому release() в [onStop] потом не держит главный поток.
     */
    fun onLeaving() {
        left = true
        saveNow()
        retryJob?.cancel()
        _adPlayer.value?.pause()
        _player.value?.let {
            it.pause()
            it.stop()
        }
    }

    fun onStop() {
        if (stopped) return
        stopped = true
        adJob?.cancel()
        // свернули раньше, чем применилась перемотка: запоминаем новое место, а не старое
        if (seekJob?.isActive == true) commitSeek()
        val p = _player.value
        if (p != null) {
            resumeAfterStartMs = p.currentPosition
            // серия ждала, пока экран сменит частоту, — это не пауза зрителя
            playAfterStart = p.playWhenReady || HoldWhileDark.held
        }
        saveNow()
        // таймер очереди (30 с) в фоне может и не сработать: Android замораживает приложение раньше
        sync.flushSoon()
        rememberPlace()
        // вместе с плеером отпускается и декодер миниатюр: чем меньше занимаем в фоне, тем реже нас закрывают
        releasePlayer()
        previews?.pause()
        // свернули: загрузка серий останавливается, скачанное остаётся
        prefetcher.pause(this)
    }

    /**
     * Памяти мало — и система закрывает приложение в фоне, а при возвращении восстанавливает экран.
     * Плеер тогда создавался по прежней ссылке: включал серию, с которой начали вечер, с того же места
     * и записывал его поверх настоящего.
     */
    private fun rememberPlace() {
        val ui = _ui.value
        val ep = ui.episode ?: return
        savedState[AT_EPISODE] = ep.id
        // −1: на экране вопрос «Продолжить с …» — он и вернётся
        savedState[AT_SEC] = if (ui.resumeAsk != null) -1 else ((pending?.positionMs ?: resumeAfterStartMs) / 1000).toInt()
        savedState[AT_PLAYING] = playAfterStart
        savedState[AT_TIME] = System.currentTimeMillis()
        away.loaded()
    }

    private fun releasePlayer() {
        tickJob?.cancel()
        retryJob?.cancel()
        session?.release()
        session = null
        _player.value?.let {
            it.removeListener(listener)
            it.release()
        }
        _player.value = null
        // слушатель уже снят — о конце просмотра он не скажет
        progress.watching.value = false
        trackSelector = null
    }

    private fun previewsFor(ep: EpisodeDto?, playing: Boolean) {
        // серия на диске — с диска, иначе худшее качество: оно легче всего
        val onDisk = ep?.let { if (isOnline(context)) episodeStore.completeHeight(it.id) else episodeStore.offlineHeight(it.id) }
        val url = ep?.let { e -> Quality.available(e).let { all -> all.firstOrNull { it.height == onDisk } ?: all.lastOrNull() }?.url(e) }
        val now = previews
        // та же серия, просто плеер создан заново (свернули и вернулись): готовые кадры остаются
        if (now != null && (ep == null || previewsOf != ep.id)) { now.close(); previews = null }
        if (ep != null) maker.attach(PreviewMaker.Host(this, ep.id, _ui.value.release?.id, ::othersMayLoad))
        if (url == null) return
        if (!playing) { previews?.pause(); return }
        previewsOf = ep.id
        (previews ?: newPreviews(ep.id, url, fromDisk = onDisk != null).also { previews = it }).start()
    }

    private fun newPreviews(id: String, url: String, fromDisk: Boolean): SeekPreviews {
        val video = episodeStore.playerSource(dataSource)
        val playlist = { episodeStore.playlistSource(dataSource.createDataSource()) }
        return SeekPreviews(
            url, viewModelScope,
            load = {
                runInterruptible(Dispatchers.IO) {
                    val source = playlist()
                    try {
                        source.open(DataSpec(android.net.Uri.parse(url)))
                        HlsPlaylist.parse(DataSourceUtil.readToEnd(source).decodeToString(), url)
                    } finally {
                        source.close()
                    }
                }
            },
            open = { MediaFrames(context, url, playlist, video::createDataSource) },
            position = { _tick.value.positionMs },
            quiet = { previewsMayLoad(fromDisk) },
            show = { _preview.value = it?.asImageBitmap() },
            log = { log.i("player", it) },
            trace = { if (BuildConfig.EMULATOR) android.util.Log.i("AppLog", it) },
            saved = { maker.load(id) }, save = { frames, whole -> maker.save(id, frames, whole) },
        )
    }

    /** Другим сериям на диске ([PreviewMaker]) можно готовить миниатюры: своих ждать не надо и серии это не мешает. */
    private fun othersMayLoad(): Boolean {
        val own = previews ?: return false
        return own.done && _tick.value.targetMs == null && previewsMayLoad(fromDisk = true)
    }

    /** Готовить миниатюры заранее можно, только когда серии ничего не угрожает: есть запас, и она не вставала. */
    private fun previewsMayLoad(fromDisk: Boolean): Boolean {
        val p = _player.value ?: return false
        if (!playsCurrent(p) || p.playbackState != Player.STATE_READY) return false
        if (System.currentTimeMillis() - lastRebufferMs in 0..PREVIEW_AFTER_STALL_MS) return false
        val end = p.duration.takeIf { it != C.TIME_UNSET } ?: return false
        if (p.bufferedPosition - p.currentPosition < PREVIEW_BUFFER_MS && p.bufferedPosition < end - 500) return false
        return fromDisk || !isMetered(context)
    }

    override fun onCleared() {
        maker.detach(this)
        previews?.close()
        previews = null
        saveNow()
        // ушли из плеера: загрузка этого аниме сразу останавливается, лишнее удаляется (§5.5)
        prefetcher.leave(this)
        sync.flushSoon()
        releasePlayer()
    }

    // ---------- таймкоды (§5.3) ----------

    /** Сохранить таймкод: каждые 5 с, на паузе, при смене эпизода, при выходе и на 95%. */
    private fun saveNow(ended: Boolean = false) {
        val ui = _ui.value
        val r = ui.release ?: return
        val ep = ui.episode ?: return
        if (ui.resumeAsk != null) return
        val p = _player.value
        // позиция плеера относится к прежнему эпизоду — для текущего её не пишем
        if (p != null && p.currentMediaItem != null && p.currentMediaItem?.mediaId != ep.id) return
        val dur = ((p?.duration?.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0L) / 1000).toInt()
            .takeIf { it > 0 } ?: (ep.duration ?: 0)
        val pos = if (ended) dur else ((p?.currentPosition ?: resumeAfterStartMs) / 1000).toInt()
        if (pos <= 0 && !ended) return
        val watched = ended || PlaybackRules.isWatched(pos, dur, ep.ending)
        if (watched) {
            savedWatched = true
            prefetcher.episodeFinished()
        }
        lastSaveMs = System.currentTimeMillis()
        // место уже записано — второй раз не пишем: плеер, который открыли и тут же закрыли,
        // не должен затирать место, записанное после него
        val place = SavedPlace(ep.id, pos, watched, durationKnown = dur > 0)
        if (place == savedPlace) return
        savedPlace = place
        val next = PlaybackRules.next(ui.episodes, ep.id)
        val t = LocalTimecode(
            episodeId = ep.id,
            releaseId = r.id,
            releaseAlias = r.alias,
            releaseName = r.name.main,
            poster = r.poster?.best(),
            episodeNumber = ep.number,
            episodeName = ep.name,
            preview = ep.preview?.best(),
            positionSec = pos,
            durationSec = dur,
            watched = watched,
            updatedAtMs = lastSaveMs,
            nextEpisodeId = next?.id,
            nextEpisodeNumber = next?.number,
        )
        progress.saveInBackground(t, viewer)
    }

    companion object {
        private const val VIDEO_SILENT_SEC = 10L

        /** Где остановились, когда свернули ([rememberPlace]). */
        private const val AT_EPISODE = "at_episode"
        private const val AT_SEC = "at_sec"
        private const val AT_PLAYING = "at_playing"
        private const val AT_TIME = "at_time"
        /** VAST 303: после цепочки обёрток объявлений нет — сети просто нечего показать. */
        const val VAST_NO_ADS = 303
        /** Запас серии, с которым можно качать и миниатюры. */
        private const val PREVIEW_BUFFER_MS = 12_000L
        /** Серия вставала на загрузку: столько миниатюры не готовим. */
        private const val PREVIEW_AFTER_STALL_MS = 60_000L

        /** «Эпизод 5 · Название». */
        fun episodeTitle(res: Resources, ep: EpisodeDto): String =
            listOfNotNull(res.getString(R.string.episode_n, ep.number), ep.name?.takeIf { it.isNotBlank() }).joinToString(" · ")
    }
}

/** Опенинг или эндинг в мс для загрузчика серий. */
private fun com.anilibertytv.shared.model.SkipRangeDto.toMs(): LongRange? {
    val a = start ?: return null
    val b = stop ?: return null
    return if (b > a) a * 1000L..b * 1000L else null
}
