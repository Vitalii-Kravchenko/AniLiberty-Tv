package com.anilibertytv.box.core.prefetch

import android.content.Context
import android.os.StatFs
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.okhttp.OkHttpDataSource
import com.anilibertytv.box.BuildConfig
import com.anilibertytv.box.core.data.DiskCache
import com.anilibertytv.box.core.datastore.UiPrefs
import com.anilibertytv.box.core.diag.AppLog
import com.anilibertytv.box.core.player.PlaybackQuality
import com.anilibertytv.box.core.util.isMetered
import com.anilibertytv.box.core.util.isOnline
import com.anilibertytv.box.core.util.networkBack
import com.anilibertytv.box.feature.release.ReleaseSnapshot
import com.anilibertytv.shared.api.AniLibertyApi
import com.anilibertytv.shared.api.ApiConfig
import com.anilibertytv.shared.model.EpisodeDto
import com.anilibertytv.shared.model.ReleaseDto
import com.anilibertytv.shared.player.PlaybackRules
import com.anilibertytv.shared.player.Quality
import com.anilibertytv.shared.prefetch.DownloadSpace
import com.anilibertytv.shared.prefetch.HlsPlaylist
import com.anilibertytv.shared.prefetch.HlsSegment
import com.anilibertytv.shared.prefetch.PrefetchCapacity
import com.anilibertytv.shared.prefetch.PrefetchRules
import com.anilibertytv.shared.storage.StorageMath
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext

/** Что сейчас с серией, поставленной на загрузку. */
enum class DownloadPhase {
    /** Ждёт своей очереди. */
    Queued,
    Loading,
    /** Серия уже была на диске («Серии заранее») — перекладывается к скачанному, интернет не нужен. */
    Saving,
    /** Нет интернета или сервер не отвечает: продолжит сама. */
    Network,
    /** Свободное место дошло до запаса системы: продолжит, когда его освободят. */
    Space,
    /** Сеть лимитная, а качать по ней не соглашались. */
    Metered,
    Done,
}

/** [height] — в каком качестве серия скачана или скачивается. */
data class EpisodeDownload(val releaseId: Int, val percent: Int, val phase: DownloadPhase, val height: Int = 0)

/** В каком качестве можно скачать серию. [usual] — в этом она скачается, если ничего не выбирать. */
data class DownloadChoice(val quality: Quality, val bytes: Long, val usual: Boolean)

/** Ответ на «Скачать»: можно сразу или сначала надо спросить. */
sealed interface DownloadAsk {
    data object Go : DownloadAsk
    /** Своего видео у серии нет, или она уже скачивается. */
    data object Nothing : DownloadAsk
    data class NoSpace(val need: Long, val free: Long) : DownloadAsk
    data class OverLimit(val need: Long, val limit: Long, val used: Long) : DownloadAsk
    data class Metered(val need: Long) : DownloadAsk
}

/**
 * Загрузка серий вручную (§5.6): по одной, кусок за куском, в том порядке, в котором их поставили. Работает и
 * после выхода из плеера; серия, которую смотрят, важнее — как и у «Серий заранее», загрузка ждёт, пока плеер
 * наберёт буфер. Очередь и скачанное переживают закрытие приложения: оборвалось — продолжит с того же куска.
 *
 * Что уже скачали «Серии заранее», из сети не берётся: кусок копируется к скачанному, а у них удаляется.
 */
@OptIn(UnstableApi::class)
@Singleton
class EpisodeDownloader @Inject constructor(
    @ApplicationContext private val context: Context,
    private val prefetched: EpisodeStore,
    private val prefetcher: EpisodePrefetcher,
    private val prefs: UiPrefs,
    private val api: AniLibertyApi,
    private val disk: DiskCache,
    private val okHttp: OkHttpClient,
    private val log: AppLog,
) {
    val store: DownloadStore = prefetched.downloads

    private val scope = CoroutineScope(SupervisorJob() + prefetcher.dispatcher)
    private val http = okHttp.newBuilder().cache(null).build()
    private val network = OkHttpDataSource.Factory(http).setUserAgent(ApiConfig.userAgent(BuildConfig.VERSION_NAME))
    private var job: Job? = null

    /** Какой серией занят загрузчик и что с ней. */
    private data class Now(val id: String, val phase: DownloadPhase)
    private val now = MutableStateFlow<Now?>(null)

    /** Работы нет или она стоит до человека (место, лимитная сеть): фоновой задаче держать приложение незачем. */
    private val _idle = MutableStateFlow(true)
    val idle: StateFlow<Boolean> = _idle.asStateFlow()

    /** Все серии, скачанные и скачиваемые: по id. */
    val states: StateFlow<Map<String, EpisodeDownload>> = combine(store.releases, now) { list, now ->
        buildMap {
            list.forEach { r ->
                r.episodes.forEach { e ->
                    put(e.id, EpisodeDownload(r.id, e.percent, if (e.complete) DownloadPhase.Done else now?.takeIf { it.id == e.id }?.phase ?: DownloadPhase.Queued, e.height))
                }
            }
        }
    }.stateIn(CoroutineScope(SupervisorJob() + Dispatchers.Default), SharingStarted.Eagerly, emptyMap())

    /** При запуске приложения: проверить скачанное и продолжить очередь. */
    fun resumeSoon() {
        scope.launch {
            runCatching { store.repair() }
            store.trace("запуск")
            if (waiting()) { start(); DownloadWorker.schedule(context) }
            store.load().forEach { savePictures(it.id) }
        }
    }

    fun waiting(): Boolean = store.load().any { r -> r.episodes.any { !it.complete } }

    // ── «Скачать» ──

    /** Качество, в котором серию уже скачали «Серии заранее»; null — не скачана или скачана вручную. */
    fun ready(ep: EpisodeDto): Quality? =
        if (store.find(ep.id) != null) null else prefetched.readyHeight(ep.id)?.let { h -> Quality.available(ep).firstOrNull { it.height == h } }

    /** Во всех качествах серии: сколько она займёт и в каком скачается сама. */
    suspend fun choices(ep: EpisodeDto, releaseId: Int = 0): List<DownloadChoice> = withContext(Dispatchers.IO) {
        val usual = quality(ep)
        Quality.available(ep).map { DownloadChoice(it, size(ep, it, releaseId), it == usual) }
    }

    /**
     * Можно ли качать [ep]. [chosen] — качество только этой серии, null — как для всех.
     * [limitAgreed], [meteredAgreed] — на что человек уже ответил «всё равно».
     */
    suspend fun ask(ep: EpisodeDto, limitAgreed: Boolean = false, meteredAgreed: Boolean = false, chosen: Quality? = null, releaseId: Int = 0): DownloadAsk = withContext(Dispatchers.IO) {
        if (store.find(ep.id) != null) return@withContext DownloadAsk.Nothing
        val q = quality(ep, chosen) ?: return@withContext DownloadAsk.Nothing
        // уже на диске: ни места, ни трафика не прибавится
        if (ready(ep) == q) return@withContext DownloadAsk.Go
        val space = prefetched.space(q.height)
        val need = need(ep, q, releaseId)
        val queued = store.load().flatMap { it.episodes }.filterNot { it.complete }.sumOf { (it.estimate - store.bytes(it.folder)).coerceAtLeast(0) }
        val fs = StatFs(context.filesDir.path)
        val free = DownloadSpace.free(fs.totalBytes, fs.availableBytes, prefetched.totalBytes(), queued)
        val limit = if (space.capacity is PrefetchCapacity.Off) 0 else space.limit
        when (val a = DownloadSpace.check(need, free, limit, store.totalBytes() + queued, limitAgreed)) {
            is DownloadSpace.Answer.NoSpace -> DownloadAsk.NoSpace(a.need, a.free)
            is DownloadSpace.Answer.OverLimit -> DownloadAsk.OverLimit(a.need, a.limit, a.used)
            DownloadSpace.Answer.Fits -> if (!meteredAgreed && isOnline(context) && isMetered(context)) DownloadAsk.Metered(need) else DownloadAsk.Go
        }
    }

    /**
     * Выбранное для этой серии, потом «Качество загрузки» из настроек. «Как в плеере» — то, в котором серию
     * включит плеер. Уже скачана «Сериями заранее» — в её качестве: второй раз не качаем. Такого у серии нет — ближайшее.
     */
    private suspend fun quality(ep: EpisodeDto, chosen: Quality? = null): Quality? =
        (chosen ?: ready(ep) ?: prefs.downloadQuality())?.let { Quality.pick(ep, it) } ?: PlaybackQuality.pick(ep, prefs.playerNow().quality, prefetched.completeHeight(ep.id)) { PlaybackQuality.auto(context) }

    /**
     * Сколько весит серия. У аниме уже есть скачанные в этом качестве — по ним: у разных аниме серии
     * отличаются вдвое, и среднее по всем не раз пропускало загрузку сверх «Места под серии».
     */
    private suspend fun size(ep: EpisodeDto, q: Quality, releaseId: Int): Long {
        val same = store.load().firstOrNull { it.id == releaseId }?.episodes.orEmpty().filter { it.complete && it.height == q.height && it.size > 0 }
        val length = if (same.isEmpty()) emptyMap() else store.page(releaseId.toString())?.release?.episodes.orEmpty().associate { it.id to (it.duration ?: 0) }
        return DownloadSpace.like(same.map { it.size to (length[it.id] ?: 0) }, ep.duration) ?: DownloadSpace.need(prefetched.perEpisode(q.height), ep.duration)
    }

    private suspend fun need(ep: EpisodeDto, q: Quality, releaseId: Int): Long {
        val ready = q.url(ep)?.let { prefetched.bytes(HlsPlaylist.folder(it)) } ?: 0
        return (size(ep, q, releaseId) - ready).coerceAtLeast(0)
    }

    /** Возвращает качество, в котором серия скачается; null — видео у неё нет. */
    suspend fun enqueue(r: ReleaseDto, ep: EpisodeDto, metered: Boolean = false, chosen: Quality? = null): Quality? = withContext(Dispatchers.IO) {
        val q = quality(ep, chosen) ?: return@withContext null
        val url = q.url(ep) ?: return@withContext null
        val size = DownloadSpace.need(prefetched.space(q.height).perEpisode, ep.duration)
        if (ready(ep) == q) kept += ep.id
        store.update { list ->
            if (list.any { x -> x.episodes.any { it.id == ep.id } }) return@update list
            val base = list.firstOrNull { it.id == r.id } ?: DownloadedRelease(r.id, r.alias, r.name.main, r.poster?.best())
            // часы приставки могли отстать: новая серия всё равно в конце очереди
            val last = list.maxOfOrNull { x -> x.episodes.maxOfOrNull { it.addedMs } ?: 0 } ?: 0
            val entry = DownloadedEpisode(ep.id, ep.number, q.height, url, estimate = size, addedMs = maxOf(System.currentTimeMillis(), last + 1), metered = metered)
            listOf(base.copy(episodes = (base.episodes + entry).sortedBy { it.number.toDoubleOrNull() ?: Double.MAX_VALUE })) + list.filterNot { it.id == r.id }
        }
        savePage(r)
        store.trace("в очередь: серия ${ep.number}")
        savePictures(r.id)
        start()
        DownloadWorker.schedule(context)
        q
    }

    /** Удалить с приставки: скачанную, недокачанную или ещё не начатую. */
    fun remove(episodeIds: List<String>) {
        // загрузчик стоял без места — теперь его прибавится: не ждём минуту
        val stopped = if (now.value?.let { it.id in episodeIds || it.phase == DownloadPhase.Space } != true) null
        else synchronized(this) { job.also { it?.cancel(); job = null } }
        scope.launch {
            // начатый кусок дописывается: стираем после него, иначе он остался бы лежать ничьим
            stopped?.join()
            episodeIds.forEach(store::removeEpisode)
            store.trace("удалено")
            start()
        }
    }

    // ── страница аниме и картинки ──

    /** Страница открыта из сети, а у аниме есть скачанные серии: сохраняем свежую (вышла новая серия). */
    suspend fun refreshPage(page: ReleaseSnapshot) = withContext(Dispatchers.IO) {
        if (!store.has(page.release.id)) return@withContext
        store.savePage(page)
        savePictures(page.release.id)
    }

    private suspend fun savePage(r: ReleaseDto) {
        // из плеера приходит только само аниме; франшиза и «Похожие» — со страницы, если её открывали
        val opened = listOf(r.alias, r.id.toString()).firstNotNullOfOrNull { disk.read(DiskCache.RELEASE_PREFIX + it, ReleaseSnapshot.serializer())?.value }
        val old = opened ?: store.page(r.id.toString())
        val members = r.members.ifEmpty { old?.release?.members.orEmpty() }
        store.savePage(ReleaseSnapshot(r.copy(episodes = PlaybackRules.ordered(r.episodes), members = members), old?.franchise, old?.similar.orEmpty()))
    }

    private val pictures = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))

    /** Картинки страницы — по одной: постер и кадры серий весят мало, видео они не мешают. */
    private fun savePictures(releaseId: Int) {
        pictures.launch {
            val page = store.page(releaseId.toString()) ?: return@launch
            for (url in store.missingImages(page)) {
                if (!store.has(releaseId) || !isOnline(context)) return@launch
                try {
                    val bytes = runInterruptible {
                        okHttp.newCall(Request.Builder().url(url).build()).execute().use { if (it.isSuccessful) it.body.bytes() else null }
                    }
                    if (bytes != null && bytes.isNotEmpty() && store.has(releaseId)) store.saveImage(releaseId, url, bytes)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    log.i("download", "картинка: ${e.javaClass.simpleName}")
                }
            }
        }
    }

    // ── очередь ──

    fun start() {
        synchronized(this) {
            if (job?.isActive == true) return
            _idle.value = false
            job = scope.launch { loop() }
        }
    }

    /** Очередь пуста — конец. Под тем же замком, что и [start]: поставленная в этот миг серия не потеряется. */
    private fun ended(): Boolean = synchronized(this) {
        if (next() != null) return false
        job = null
        now.value = null
        _idle.value = true
        true
    }

    /** Сначала то, что уже скачали «Серии заранее»: пока ждёт очереди, они могут это удалить. */
    private fun next(): DownloadedEpisode? {
        val queue = store.load().flatMap { it.episodes }.filterNot { it.complete }.sortedBy { it.addedMs }
        if (queue.isEmpty()) return null
        val ready = prefetched.load().flatMap { r -> r.episodes.filter { it.segments > 0 }.map { it.folder } }.toSet()
        return queue.firstOrNull { it.folder in ready && prefetched.bytes(it.folder) > 0 } ?: queue.first()
    }

    private suspend fun loop() {
        var failures = 0
        var written = CHECK_EVERY
        while (coroutineContext.isActive) {
            val e = next() ?: if (ended()) return else continue
            try {
                val segments = segments(e)
                val seg = segments.firstOrNull { !store.holds(it.key()) }
                // новая серия — новая проверка места
                if (seg == null) { completed(e, segments); written = CHECK_EVERY; continue }
                if (written >= CHECK_EVERY) {
                    written = 0
                    if (!room()) {
                        set(e, DownloadPhase.Space)
                        _idle.value = true
                        delay(60_000)
                        written = CHECK_EVERY
                        continue
                    }
                }
                if (!prefetched.holds(seg.key())) {
                    if (!isOnline(context)) { waitNetwork(e); continue }
                    if (!e.metered && isMetered(context)) {
                        set(e, DownloadPhase.Metered)
                        _idle.value = true
                        delay(30_000)
                        continue
                    }
                    // плеер первый: буфер упал — ждём, пока наберётся снова
                    if (prefetcher.playerNeedsNetwork()) {
                        set(e, DownloadPhase.Loading)
                        while (prefetcher.playerNeedsNetwork(resume = true)) delay(500)
                        continue
                    }
                }
                _idle.value = false
                set(e, if (prefetched.holds(seg.key())) DownloadPhase.Saving else DownloadPhase.Loading)
                written += download(seg) ?: continue
                failures = 0
                store.edit(e.id) { it.copy(segments = segments.size, done = segments.count { s -> store.holds(s.key()) }) }
                store.trace("загрузка")
            } catch (x: CancellationException) {
                throw x
            } catch (x: Exception) {
                if (!coroutineContext.isActive) throw CancellationException()
                failures++
                log.w("download", "серия ${e.number}: ${x.javaClass.simpleName}${(x as? HttpDataSource.InvalidResponseCodeException)?.let { " ${it.responseCode}" } ?: ""}")
                // место кончилось раньше, чем мы проверили
                written = CHECK_EVERY
                if (isOnline(context)) {
                    set(e, DownloadPhase.Network)
                    // сервер мог переложить файлы: список кусков и адрес серии берём заново
                    if (x is HttpDataSource.InvalidResponseCodeException || x is BadAnswer) refresh(e)
                    delay(DownloadSpace.retryDelayMs(failures))
                } else {
                    waitNetwork(e)
                }
            }
        }
    }

    private fun set(e: DownloadedEpisode, phase: DownloadPhase) {
        now.value = Now(e.id, phase)
    }

    private suspend fun waitNetwork(e: DownloadedEpisode) {
        set(e, DownloadPhase.Network)
        // сеть могла вернуться между проверкой и подпиской — раз в полминуты смотрим и сами
        withTimeoutOrNull(30_000) { networkBack(context).first() }
    }

    private class BadAnswer(code: Int) : IOException("HTTP $code")

    /** Куски серии: из сохранённого списка, иначе из сети; он сразу ложится рядом с серией. */
    private suspend fun segments(e: DownloadedEpisode): List<HlsSegment> {
        val saved = prefetched.savedPlaylist(e.url)
        val text = saved ?: run {
            if (!isOnline(context)) throw IOException("нет сети")
            set(e, DownloadPhase.Loading)
            runInterruptible {
                http.newCall(Request.Builder().url(e.url).header("User-Agent", ApiConfig.userAgent(BuildConfig.VERSION_NAME)).build()).execute().use { r ->
                    if (!r.isSuccessful) throw BadAnswer(r.code)
                    r.body.string()
                }
            }
        }
        val list = HlsPlaylist.parse(text, e.url)
        if (list.isEmpty()) throw IOException("пустой плейлист")
        store.savePlaylist(e.url, text)
        if (e.segments != list.size) store.edit(e.id) { it.copy(segments = list.size, done = list.count { s -> store.holds(s.key()) }) }
        return list
    }

    /** Адрес серии на сервере мог смениться: спрашиваем аниме заново. */
    private suspend fun refresh(e: DownloadedEpisode) {
        store.forgetPlaylist(e.url)
        val r = store.load().firstOrNull { x -> x.episodes.any { it.id == e.id } } ?: return
        val fresh = runCatching { api.release(r.key) }.getOrNull() ?: return
        val ep = fresh.episodes.firstOrNull { it.id == e.id } ?: return
        val url = Quality.available(ep).let { all -> all.firstOrNull { it.height == e.height } ?: all.firstOrNull() }?.url(ep) ?: return
        savePage(fresh)
        if (HlsPlaylist.key(url) == HlsPlaylist.key(e.url)) return
        val height = Quality.available(ep).firstOrNull { it.url(ep) == url }?.height ?: e.height
        store.removeFolder(e.folder)
        store.edit(e.id) { it.copy(url = url, height = height, segments = 0, done = 0) }
    }

    /**
     * Один кусок целиком; возвращает его размер. Скачанное «Сериями заранее» переносится, а не качается.
     * null — уступили плееру: он начал серию или встал, а кусок в 5–10 МБ занимал бы интернет ещё несколько
     * секунд. Что успели скачать, остаётся на диске, продолжим с этого же байта.
     */
    private suspend fun download(seg: HlsSegment): Long? = coroutineScope {
        val key = seg.key()
        val source = CacheDataSource.Factory().setCache(store.cache).setCacheKeyFactory(store.keys).setUpstreamDataSourceFactory(prefetched.reading(network)).createDataSource()
        val writer = CacheWriter(source, DataSpec.Builder().setUri(seg.url).setKey(key).build(), null, null)
        val gaveWay = AtomicBoolean()
        // поток загрузчика занят чтением — следим из другого
        val watch = if (prefetched.holds(key)) null else launch(Dispatchers.Default) {
            while (!prefetcher.playerNeedsNetwork()) delay(300)
            gaveWay.set(true)
            writer.cancel()
        }
        try {
            runInterruptible { writer.cache() }
        } catch (x: InterruptedIOException) {
            if (gaveWay.get()) return@coroutineScope null
            throw x
        } finally {
            watch?.cancel()
        }
        if (prefetched.cache.getCachedBytes(key, 0, Long.MAX_VALUE) > 0) prefetched.cache.removeResource(key)
        store.cache.getCachedBytes(key, 0, Long.MAX_VALUE)
    }

    private suspend fun completed(e: DownloadedEpisode, segments: List<HlsSegment>) {
        val size = store.bytes(e.folder)
        store.edit(e.id) { it.copy(complete = true, size = size, segments = segments.size, done = segments.size) }
        // у «Серий заранее» от неё ничего не осталось — убираем и из их списка, во всех качествах
        prefetched.load().forEach { r -> r.episodes.filter { it.episodeId == e.id }.forEach { prefetched.removeEpisode(r.id, it.folder) } }
        val r = store.load().firstOrNull { x -> x.episodes.any { it.id == e.id } } ?: return
        val minutes = (store.page(r.id.toString())?.release?.episodes?.firstOrNull { it.id == e.id }?.duration ?: 0) / 60
        // среднее считается для обычной серии: фильм или пятиминутка его бы сбили
        if (minutes in 20..28) prefetched.recordSize(e.height, size)
        savePictures(r.id)
        now.value = null
        if (!kept.remove(e.id)) _finished.value = Finished(r.name, e.number, _finished.value.count + 1)
        store.trace("готово: серия ${e.number}")
    }

    /** Последняя скачанная серия — для подсказки внизу экрана. */
    data class Finished(val name: String = "", val number: String = "", val count: Int = 0)
    /** Оставлены из «Серий заранее»: «скачан» о них не говорим — ничего не скачивалось. */
    private val kept: MutableSet<String> = java.util.Collections.synchronizedSet(HashSet())
    private val _finished = MutableStateFlow(Finished())
    val finished: StateFlow<Finished> = _finished.asStateFlow()

    /** Запас системы цел. Нет — сначала место отдают «Серии заранее», кроме аниме, которое сейчас смотрят. */
    private fun room(): Boolean {
        fun need(): Long = StatFs(context.filesDir.path).let { StorageMath.reserve(it.totalBytes) - it.availableBytes }
        val need = need()
        if (need <= 0) return true
        val items = prefetched.load().map { PrefetchRules.Item(it.id, it.lastWatchedMs, prefetched.bytes(it)) }
        PrefetchRules.evict(items, prefetcher.nowPlaying, need).forEach(prefetched::removeRelease)
        return (need() <= 0).also { if (!it) log.w("download", "мало места: загрузка ждёт") }
    }

    private fun HlsSegment.key() = HlsPlaylist.key(url)

    private companion object {
        /** Свободное место проверяем раз в ~50 МБ. */
        const val CHECK_EVERY = 50 * StorageMath.MB
    }
}
