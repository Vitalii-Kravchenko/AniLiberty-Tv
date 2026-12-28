package com.anilibertytv.box.core.prefetch

import android.content.Context
import android.os.Process
import android.os.StatFs
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.okhttp.OkHttpDataSource
import coil3.SingletonImageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import com.anilibertytv.box.core.util.isMetered
import com.anilibertytv.shared.image.ImageUrlResolver
import com.anilibertytv.box.BuildConfig
import com.anilibertytv.box.core.diag.AppLog
import com.anilibertytv.shared.api.ApiConfig
import com.anilibertytv.shared.model.EpisodeDto
import com.anilibertytv.shared.model.ReleaseDto
import com.anilibertytv.shared.player.Quality
import com.anilibertytv.shared.prefetch.HlsPlaylist
import com.anilibertytv.shared.prefetch.HlsSegment
import com.anilibertytv.shared.prefetch.PrefetchCapacity
import com.anilibertytv.shared.prefetch.PrefetchMode
import com.anilibertytv.shared.prefetch.PrefetchRules
import com.anilibertytv.shared.prefetch.PrefetchSpeed
import com.anilibertytv.shared.storage.StorageMath
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.Executors
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext

/** Что сейчас смотрят: серия, следующая за ней и качество (§5.5). */
data class PlaySession(
    val release: ReleaseDto,
    val episode: EpisodeDto,
    val next: EpisodeDto?,
    val quality: Quality,
    /** Опенинг и эндинг, если их пропускают автоматически, — мс; их сегменты не качаем. */
    val skip: List<LongRange> = emptyList(),
    val nextSkip: List<LongRange> = emptyList(),
    /**
     * В каком качестве плеер включит следующую серию — в нём её и качаем. Не то же, что [quality]:
     * серию начали до Wi-Fi в 720p, а следующая пойдёт в 1080p, и скачанная в 720p пропадала зря.
     */
    val nextQuality: () -> Quality? = { quality },
    /** Чей это просмотр: прежний плеер закрывается уже после того, как новый начал серию. */
    val owner: Any? = null,
    /** С какого места включили серию: продолжили с середины — эту часть уже смотрели. */
    val startMs: Long = 0,
)

/** Для плеера: докуда текущая серия уже на диске и готова ли следующая. */
data class PrefetchProgress(val episodeId: String? = null, val cachedToMs: Long = 0, val nextReady: Boolean = false)

/**
 * «Серии заранее» (§5.5): один загрузчик, один сегмент за раз, по порядку. Сначала текущая серия
 * от конца буфера плеера до конца, потом следующая. Плеер всегда первый: при буфере ниже 20 с загрузка
 * ждёт. Только пока плеер этого аниме открыт и приложение на экране — в фоне не качаем никогда.
 */
@OptIn(UnstableApi::class)
@Singleton
class EpisodePrefetcher @Inject constructor(
    @ApplicationContext private val context: Context,
    private val store: EpisodeStore,
    okHttp: OkHttpClient,
    private val log: AppLog,
) {
    // свой поток с низким приоритетом: запись на медленную флеш-память не мешает интерфейсу
    // Им же пользуется загрузка вручную (EpisodeDownloader): два куска сразу не качаются никогда
    internal val dispatcher = Executors.newSingleThreadExecutor { r ->
        Thread({ Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND); r.run() }, "prefetch")
    }.asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val http = okHttp.newBuilder().cache(null).build()
    private val upstream = OkHttpDataSource.Factory(http).setUserAgent(ApiConfig.userAgent(BuildConfig.VERSION_NAME))

    private var job: Job? = null
    @Volatile private var session: PlaySession? = null
    @Volatile private var positionMs = 0L
    @Volatile private var durationMs = 0L
    @Volatile private var bufferedAheadMs = 0L
    @Volatile private var playing = false
    /** Играет или хочет играть: встал на загрузку — всё ещё да. */
    @Volatile private var wants = false
    @Volatile private var loading = false
    @Volatile private var watchedMs = 0L
    /** С какого места продолжили аниме: столько уже смотрели до этого. */
    @Volatile private var startMs = 0L
    @Volatile private var finished = false
    /** Серии этого аниме были на диске ещё до начала просмотра. Только в потоке загрузчика. */
    private var hadBefore = false
    /** Только в потоке загрузчика. */
    private val speed = PrefetchSpeed()
    private var lastProgressAt = 0L
    private val playlists = HashMap<String, List<HlsSegment>>()
    /** Их текст — на диск, когда серия начнёт загружаться: без него она не откроется без сети. */
    private val playlistTexts = HashMap<String, String>()

    private val _progress = MutableStateFlow(PrefetchProgress())
    val progress: StateFlow<PrefetchProgress> = _progress.asStateFlow()

    /** Уборка при запуске приложения: давно не смотренное и обрывки (§5.5 п.2). */
    fun cleanupSoon() {
        scope.launch { runCatching { store.cleanup() } }
    }

    /** Мало памяти (§14 п.3): разобранные плейлисты прочитаются заново при надобности. */
    fun trimMemory() {
        scope.launch { playlists.clear(); playlistTexts.clear() }
    }

    /** Плеер начал серию (или сменил качество). */
    fun begin(s: PlaySession) {
        val old = session
        if (old != null && old.release.id != s.release.id) finish()
        if (old == null || old.release.id != s.release.id) {
            watchedMs = 0
            startMs = s.startMs
            finished = false
            scope.launch { hadBefore = store.load().any { it.id == s.release.id } }
        }
        session = s
        // не ноль: до первого тика плеера загрузчик взял бы кусок с начала серии
        positionMs = s.startMs
        durationMs = 0
        bufferedAheadMs = 0
        _progress.value = PrefetchProgress(s.episode.id)
        scope.launch { keepOnly(s); ready(s) }
        start()
    }

    /**
     * Из тика плеера: позиция, длительность, буфер вперёд, идёт ли воспроизведение ([isPlaying] — нет и
     * тогда, когда серия встала на загрузку), не на паузе ли ([wantsPlay]) и качает ли плеер сам ([isLoading]).
     */
    fun progress(position: Long, duration: Long, bufferedAhead: Long, isPlaying: Boolean, wantsPlay: Boolean = isPlaying, isLoading: Boolean = false) {
        val now = System.currentTimeMillis()
        if (isPlaying && playing && lastProgressAt > 0) watchedMs += (now - lastProgressAt).coerceIn(0, 1_000)
        lastProgressAt = now
        positionMs = position
        durationMs = duration
        bufferedAheadMs = bufferedAhead
        playing = isPlaying
        wants = wantsPlay
        loading = isLoading
    }

    private fun playerFirst(below: Long) = PrefetchRules.playerFirst(wants, loading, positionMs, durationMs, bufferedAheadMs, below)

    /** Аниме, которое сейчас открыто в плеере. */
    val nowPlaying: Int? get() = session?.release?.id

    /** Плееру сейчас нужен интернет: загрузка вручную ждёт так же, как и «Серии заранее». */
    fun playerNeedsNetwork(resume: Boolean = false): Boolean = session != null && playerFirst(if (resume) RESUME_AT_MS else PrefetchRules.PAUSE_BELOW_MS)

    /** Серию досмотрели до конца: «попробовал и закрыл» уже не про этот случай. */
    fun episodeFinished() {
        finished = true
    }

    /** Приложение свернули: загрузка останавливается, скачанное остаётся. */
    fun pause(owner: Any? = null) {
        if (session?.owner !== owner) return
        job?.cancel()
        job = null
        lastProgressAt = 0
        // плеер на экране не играет: загрузке вручную его ждать незачем
        playing = false
        wants = false
        loading = false
    }

    fun resume() {
        if (session != null) start()
    }

    /**
     * Ушли из плеера этого аниме: загрузка сразу останавливается, лишнее удаляется (§5.5 п.2).
     * Новый плеер (следующий сезон, карточка главного экрана ТВ) уже начал свою серию — его не трогаем.
     */
    fun leave(owner: Any? = null) {
        if (session?.owner === owner) finish()
    }

    private fun finish() {
        val s = session ?: return
        session = null
        job?.cancel()
        job = null
        lastProgressAt = 0
        val watched = startMs + watchedMs
        val done = finished
        _progress.value = PrefetchProgress()
        scope.launch {
            when (PrefetchRules.onLeave(watched, done, hadBefore)) {
                PrefetchRules.Keep.Nothing -> store.removeRelease(s.release.id)
                PrefetchRules.Keep.CurrentAndCompleteNext -> {
                    store.load().firstOrNull { it.id == s.release.id }?.episodes
                        ?.filter { it.episodeId != s.episode.id && !it.complete }
                        ?.forEach { store.removeEpisode(s.release.id, it.folder) }
                    touch(s.release.id)
                }
            }
            store.trace("ушли из плеера")
        }
    }

    private fun start() {
        if (job?.isActive == true) return
        job = scope.launch { loop() }
    }

    /** Другая серия этого же аниме: всё, кроме новой текущей и следующей за ней, удаляется. */
    private fun keepOnly(s: PlaySession) {
        store.dropLost()
        val keep = setOfNotNull(s.episode.id, s.next?.id)
        store.load().firstOrNull { it.id == s.release.id }?.episodes
            ?.filter { it.episodeId !in keep }
            ?.forEach { store.removeEpisode(s.release.id, it.folder) }
        touch(s.release.id)
        store.trace("серия ${s.episode.number}")
    }

    private fun touch(id: Int) = store.update { list -> list.map { if (it.id == id) it.copy(lastWatchedMs = store.now(list)) else it } }

    private suspend fun loop() {
        var written = 0L
        while (coroutineContext.isActive) {
            val s = session ?: return
            ready(s)
            val settings = store.settings.first()
            if (settings.mode == PrefetchMode.Off || restricted()) { store.trace("ждём: выключено или лимитная сеть"); delay(10_000); continue }
            // первые 5 мин аниме «пробуют» (вернулись к нему — 2 мин): работает только обычный буфер плеера
            if (!PrefetchRules.canStart(watchedMs, startMs, hadBefore)) { delay(2_000); continue }
            val space = store.space(s.quality.height)
            if (space.capacity is PrefetchCapacity.Off) {
                // места нет — и кеш в это время могла стереть сама система
                store.dropLost()
                store.trace("ждём: нет места")
                delay(60_000)
                continue
            }
            // плеер первый: буфер упал — ждём, пока наберётся снова
            if (playerFirst(PrefetchRules.PAUSE_BELOW_MS)) {
                while (session === s && playerFirst(RESUME_AT_MS)) delay(500)
                continue
            }
            val target = try {
                target(s, settings.mode, space.capacity)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log.w("prefetch", "плейлист серии: ${e.javaClass.simpleName}")
                delay(30_000)
                continue
            }
            if (target == null) {
                // серия стала «целиком» только что, а не с последним сегментом: плееру — «Загружено»
                publish(s)
                delay(3_000)
                continue
            }
            // лимит: сначала освобождаем место от давно смотренных аниме, текущее не трогаем
            val segment = segmentEstimate(target)
            if (store.totalBytes() + segment > space.limit) {
                val items = store.load().map { PrefetchRules.Item(it.id, it.lastWatchedMs, store.bytes(it)) }
                PrefetchRules.evict(items, s.release.id, store.totalBytes() + segment - space.limit).forEach(store::removeRelease)
                if (store.totalBytes() + segment > space.limit) { delay(30_000); continue }
            }
            // каждые ~50 МБ — свободное место не ниже запаса системы
            if (written >= 50 * StorageMath.MB) {
                written = 0
                if (!safeSpace(s)) { store.trace("ждём: мало места"); delay(60_000); continue }
            }
            written += download(target) ?: run { delay(10_000); 0L }
            publish(s)
            store.trace("загрузка")
        }
    }

    private data class Target(val ep: EpisodeDto, val quality: Quality, val seg: HlsSegment, val folder: String, val durationMs: Long)

    /** Следующий сегмент: текущая серия — от конца буфера плеера, потом следующая с начала. */
    private suspend fun target(s: PlaySession, mode: PrefetchMode, capacity: PrefetchCapacity): Target? {
        val cur = segments(s.episode, s.quality) ?: return null
        PrefetchRules.order(cur, positionMs, bufferedAheadMs, loading, s.skip).map { cur[it] }.firstOrNull { !store.isComplete(it.key()) }
            ?.let { return Target(s.episode, s.quality, it, HlsPlaylist.folder(cur.first().url), it.durationMs).also { t -> register(s, t) } }
        val curFolder = HlsPlaylist.folder(cur.first().url)
        if (PrefetchRules.wanted(cur, 0, s.skip).all { store.isComplete(cur[it].key()) }) completed(s, s.episode, s.quality, curFolder, s.skip.isEmpty())
        // сюда доходим, только когда текущая серия на диске от места просмотра до конца
        val next = s.next ?: return null
        val quality = s.nextQuality() ?: return null
        val room = if (quality == s.quality) capacity else store.space(quality.height).capacity
        if (!speed.enough(System.currentTimeMillis()) || !PrefetchRules.wantsNext(mode, room, currentComplete = true, positionMs, durationMs, hasNext = true)) return null
        val nxt = segments(next, quality) ?: return null
        val folder = HlsPlaylist.folder(nxt.first().url)
        PrefetchRules.wanted(nxt, 0, s.nextSkip).map { nxt[it] }.firstOrNull { !store.isComplete(it.key()) }
            ?.let { return Target(next, quality, it, folder, it.durationMs).also { t -> register(s, t) } }
        completed(s, next, quality, folder, s.nextSkip.isEmpty())
        return null
    }

    /** Серия целиком на диске: отметка, замер размера и удаление её копии в другом качестве. */
    private suspend fun completed(s: PlaySession, ep: EpisodeDto, q: Quality, folder: String, measure: Boolean) {
        val entry = store.load().firstOrNull { it.id == s.release.id }?.episodes?.firstOrNull { it.folder == folder } ?: return
        savePlaylist(ep, q) // серия скачана прошлой версией — плейлиста у неё ещё нет
        if (entry.complete) return
        val size = store.bytes(folder)
        store.update { list ->
            list.map { r -> if (r.id != s.release.id) r else r.copy(episodes = r.episodes.map { if (it.folder == folder) it.copy(complete = true, size = size) else it }) }
        }
        if (measure) store.recordSize(q.height, size)
        store.load().firstOrNull { it.id == s.release.id }?.episodes
            ?.filter { it.episodeId == ep.id && it.folder != folder }
            ?.forEach { store.removeEpisode(s.release.id, it.folder) }
    }

    private fun savePlaylist(ep: EpisodeDto, q: Quality) {
        val url = q.url(ep) ?: return
        playlistTexts[url]?.let { store.savePlaylist(url, it) }
    }

    private fun register(s: PlaySession, t: Target) {
        savePlaylist(t.ep, t.quality)
        val list = store.load()
        val r = list.firstOrNull { it.id == s.release.id }
        if (r?.episodes?.any { it.folder == t.folder } == true) return
        savePicture(t.ep)
        val entry = CachedEpisode(t.ep.id, t.ep.number, t.quality.height, t.folder, segments = playlists[t.quality.url(t.ep)]?.size ?: 0)
        store.update { all ->
            val base = all.firstOrNull { it.id == s.release.id }
                ?: CachedRelease(s.release.id, s.release.alias, s.release.name.main, s.release.poster?.best())
            listOf(base.copy(lastWatchedMs = store.now(all), episodes = base.episodes + entry)) + all.filterNot { it.id == s.release.id }
        }
    }

    /** Кадр серии — в кеш картинок: без интернета «Следующий эпизод» и список серий остались бы без него. */
    private fun savePicture(ep: EpisodeDto) {
        val url = ImageUrlResolver.resolve(ep.preview?.best()) ?: return
        runCatching { SingletonImageLoader.get(context).enqueue(ImageRequest.Builder(context).data(url).memoryCachePolicy(CachePolicy.DISABLED).build()) }
    }

    private suspend fun segments(ep: EpisodeDto, q: Quality): List<HlsSegment>? {
        val url = q.url(ep) ?: return null
        playlists[url]?.let { return it }
        val text = runInterruptible {
            http.newCall(Request.Builder().url(url).header("User-Agent", ApiConfig.userAgent(BuildConfig.VERSION_NAME)).build()).execute().use { r ->
                if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
                r.body.string()
            }
        }
        val list = HlsPlaylist.parse(text, url).takeIf { it.isNotEmpty() } ?: return null
        if (playlists.size > 8) { playlists.clear(); playlistTexts.clear() }
        playlists[url] = list
        playlistTexts[url] = text
        return list
    }

    /** Скачать сегмент целиком; null — ошибка сети (попробуем позже). Возвращает записанные байты. */
    private suspend fun download(t: Target): Long? {
        val source = CacheDataSource.Factory().setCache(store.cache).setCacheKeyFactory(store.keys).setUpstreamDataSourceFactory(upstream).createDataSource()
        val spec = DataSpec.Builder().setUri(t.seg.url).setKey(t.seg.key()).build()
        val writer = CacheWriter(source, spec, null, null)
        val handle = coroutineContext.job.invokeOnCompletion { writer.cancel() }
        val started = System.currentTimeMillis()
        return try {
            runInterruptible { writer.cache() }
            val bytes = store.cache.getCachedBytes(t.seg.key(), 0, Long.MAX_VALUE)
            val now = System.currentTimeMillis()
            if (speed.add(now - started, t.durationMs, now)) store.trace("следующая подождёт: медленный интернет")
            bytes
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (coroutineContext.isActive) log.w("prefetch", "сегмент ${t.seg.url.substringAfterLast('/')}: ${e.javaClass.simpleName}")
            // список кусков мог устареть (подпись адресов вышла, пока стояли на паузе, файлы переложили):
            // с прежним отказ повторялся бы до конца просмотра. Берём свежий
            t.quality.url(t.ep)?.let { playlists.remove(it); playlistTexts.remove(it) }
            null
        } finally {
            handle.dispose()
        }
    }

    /** Свободное упало ниже запаса системы: удаляем серии давно смотренных аниме, качать перестаём. */
    private fun safeSpace(s: PlaySession): Boolean {
        val fs = StatFs(context.filesDir.path)
        val need = StorageMath.reserve(fs.totalBytes) - fs.availableBytes
        if (need <= 0) return true
        val items = store.load().map { PrefetchRules.Item(it.id, it.lastWatchedMs, store.bytes(it)) }
        PrefetchRules.evict(items, s.release.id, need).forEach(store::removeRelease)
        log.w("prefetch", "мало места: загрузка остановлена")
        return false
    }

    private fun segmentEstimate(t: Target): Long {
        val list = playlists[t.quality.url(t.ep)]
        val n = list?.size?.takeIf { it > 0 } ?: 150
        return com.anilibertytv.shared.prefetch.PrefetchSpace.upper(t.quality.height) / n
    }

    /** Лимитная сеть (раздача с телефона) или экономия трафика — только обычный буфер плеера. */
    private fun restricted(): Boolean = isMetered(context)

    private suspend fun publish(s: PlaySession) {
        val cur = playlists[s.quality.url(s.episode)] ?: return
        // ближайшее — в памяти плеера, дальше — на диске
        var to = positionMs + bufferedAheadMs
        for (seg in cur) {
            if (seg.startMs + seg.durationMs <= to) continue
            if (!store.isComplete(seg.key())) break
            to = seg.startMs + seg.durationMs
        }
        if (session === s) _progress.value = PrefetchProgress(s.episode.id, to, nextReady(s))
    }

    /** «Загружено» на карточке — только если плеер включит именно скачанное качество. */
    private fun nextReady(s: PlaySession) = s.next?.let { n -> store.completeHeight(n.id)?.let { it == s.nextQuality()?.height } } == true

    /**
     * Следующая серия могла лежать на диске ещё с прошлого раза: говорим об этом сразу, а не когда
     * загрузчик начнёт работать. Вернулись за минуту до конца — его двух минут ждать уже некогда.
     */
    private fun ready(s: PlaySession) {
        val ready = nextReady(s)
        _progress.update { if (session === s && it.episodeId == s.episode.id) it.copy(nextReady = ready) else it }
    }

    private fun HlsSegment.key() = HlsPlaylist.key(url)

    private companion object {
        /** Буфер снова набран — загрузка продолжается (у слабой приставки буфер плеера 30 с). */
        const val RESUME_AT_MS = 25_000L
    }
}
