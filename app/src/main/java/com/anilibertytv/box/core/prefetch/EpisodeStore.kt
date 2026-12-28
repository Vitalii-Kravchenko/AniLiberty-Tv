package com.anilibertytv.box.core.prefetch

import com.anilibertytv.shared.player.Quality
import android.app.ActivityManager
import android.content.Context
import android.os.StatFs
import android.os.storage.StorageManager
import android.util.Log
import androidx.annotation.OptIn
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import com.anilibertytv.box.BuildConfig
import com.anilibertytv.box.core.datastore.appPrefs
import com.anilibertytv.box.core.datastore.save
import com.anilibertytv.shared.prefetch.HlsPlaylist
import com.anilibertytv.shared.prefetch.PrefetchCapacity
import com.anilibertytv.shared.prefetch.PrefetchMode
import com.anilibertytv.shared.prefetch.PrefetchRules
import com.anilibertytv.shared.prefetch.PrefetchSpace
import com.anilibertytv.box.core.util.BoxClock
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** Скачанная серия одного качества. [folder] — общая часть ключей её сегментов. */
@Serializable
data class CachedEpisode(
    val episodeId: String,
    val number: String,
    val height: Int,
    val folder: String,
    val segments: Int = 0,
    val complete: Boolean = false,
    /** Сколько байт было, когда серию докачали: стало меньше — система что-то стёрла. */
    val size: Long = 0,
)

/** Аниме, у которого есть скачанные серии (§5.5 п.2: очистка — по аниме). */
@Serializable
data class CachedRelease(
    val id: Int,
    val alias: String,
    val name: String,
    val poster: String? = null,
    val lastWatchedMs: Long = 0,
    val episodes: List<CachedEpisode> = emptyList(),
)

/** Настройки «Серий заранее»: режим, лимит (null — «Авто») и средний размер серии по качествам. */
data class PrefetchSettings(val mode: PrefetchMode = PrefetchMode.Both, val manualLimit: Long? = null)

/** Сколько места есть и можно ли качать (макеты 35–37). */
data class SpaceInfo(
    val total: Long,
    val free: Long,
    val ours: Long,
    val available: Long,
    val limit: Long,
    val perEpisode: Long,
    val height: Int,
    val capacity: PrefetchCapacity,
)

/**
 * Серии на диске (§5.5): кеш Media3 в `cacheDir/episodes` (Android может сам его освободить)
 * и список аниме с их сериями в `filesDir/prefetch/index.json`. Кеш не вытесняет сам —
 * что удалять, решают правила [PrefetchRules].
 */
@OptIn(UnstableApi::class)
@Singleton
class EpisodeStore @Inject constructor(
    @ApplicationContext context: Context,
    /** Скачанное вручную (§5.6): играет раньше всего остального и второй раз не качается. */
    val downloads: DownloadStore,
) : SegmentCache(context, File(context.cacheDir, "episodes")) {
    constructor(context: Context) : this(context, DownloadStore(context))

    private val indexFile = File(context.filesDir, "prefetch/index.json")
    private val lock = Any()
    private val clock = BoxClock(context)

    /** Время просмотра для списка [all]: часы приставки могли отстать ([BoxClock]). */
    fun now(all: List<CachedRelease>): Long = clock.stamp(System.currentTimeMillis()) { all.maxOfOrNull { it.lastWatchedMs } ?: 0L }

    private val _releases = MutableStateFlow<List<CachedRelease>>(emptyList())
    val releases: StateFlow<List<CachedRelease>> = _releases.asStateFlow()
    private var loaded = false

    /** Миниатюры перемотки серий, которые есть на диске. */
    val thumbs: ThumbStore = downloads.thumbs.also { it.owner { load().flatMap { r -> r.episodes.map { e -> e.episodeId } } } }

    /**
     * Источник для плеера: скачанное вручную, потом «Серии заранее», остальное из сети. Сам плеер в кеш
     * не пишет: место занимают только загрузчики, по правилам и в пределах лимита.
     *
     * Откуда читать, решаем при каждом открытии: плеер держит источник всю серию, а загрузка могла
     * начаться посреди неё и забрать куски из «Серий заранее».
     */
    fun playerSource(upstream: DataSource.Factory): DataSource.Factory {
        val own = reading(upstream)
        val both by lazy { downloads.reading(own) }
        return DataSource.Factory { LateDataSource { if (downloads.any()) both else own } }
    }

    // ── плейлист серии ──

    /** Есть ли на диске серия, которой принадлежит этот плейлист. */
    fun has(playlistUrl: String): Boolean = HlsPlaylist.folder(playlistUrl).let { f -> load().any { r -> r.episodes.any { it.folder == f } } }

    fun savedPlaylist(url: String): String? = downloads.savedPlaylist(url) ?: readPlaylist(url)

    /**
     * Плейлист для плеера: из сети, а не вышло — сохранённый вместе с серией. Скачанной вручную сеть не
     * нужна совсем: при плохом интернете она ждала бы ответа, хотя вся лежит на приставке.
     */
    fun playlistSource(net: DataSource): DataSource = PlaylistSource(net, ::savedPlaylist, first = downloads::wholePlaylist)

    // ── список аниме ──

    fun load(): List<CachedRelease> = synchronized(lock) {
        if (!loaded) {
            loaded = true
            _releases.value = runCatching { json.decodeFromString<List<CachedRelease>>(indexFile.readText()) }.getOrDefault(emptyList())
        }
        _releases.value
    }

    fun update(f: (List<CachedRelease>) -> List<CachedRelease>) = synchronized(lock) {
        val next = f(load())
        _releases.value = next
        runCatching {
            indexFile.parentFile?.mkdirs()
            val tmp = File(indexFile.path + ".tmp")
            tmp.writeText(json.encodeToString(next))
            tmp.renameTo(indexFile)
        }
    }

    // ── байты на диске ──

    /** Сегмент целиком на диске: здесь или среди скачанного вручную. */
    fun isComplete(key: String): Boolean = downloads.isComplete(key) || holds(key)

    /** Качество (высота), в котором серия уже скачана целиком; по списку, без чтения самого кеша. */
    fun completeHeight(episodeId: String): Int? = downloads.completeHeight(episodeId)
        ?: load().firstNotNullOfOrNull { r -> r.episodes.firstOrNull { it.episodeId == episodeId && it.complete }?.height }

    /** В каком качестве серию целиком скачали «Серии заранее»; скачанная вручную не в счёт. */
    fun readyHeight(episodeId: String): Int? =
        load().firstNotNullOfOrNull { r -> r.episodes.firstOrNull { it.episodeId == episodeId && it.complete }?.height }

    /** Серия целиком на диске и адрес её плейлиста: из него можно достать миниатюры без сети. */
    data class OnDisk(val episodeId: String, val playlist: String)

    /** Все такие серии: сначала аниме [first] (его сейчас смотрят), потом скачанное вручную, потом остальное. */
    fun onDisk(first: Int?): List<OnDisk> {
        val early = load().flatMap { r -> r.episodes.filter { it.complete }.map { r.id to it } }
        val saved = downloads.load().flatMap { r -> r.episodes.filter { it.complete }.map { Triple(r.id, it.addedMs, OnDisk(it.id, it.url)) } }
            .sortedBy { it.second }.map { it.first to it.third }
        val found = saved + early.mapNotNull { (id, e) -> playlistKey(e.folder)?.let { id to OnDisk(e.episodeId, it) } }
        return found.sortedByDescending { it.first == first }.map { it.second }.distinctBy { it.episodeId }
    }

    /** Без сети выбирать не из чего: качество, в котором серии на диске больше всего, пусть и не вся. */
    fun offlineHeight(episodeId: String): Int? = completeHeight(episodeId)
        ?: (load().flatMap { it.episodes }.filter { it.episodeId == episodeId }.map { it.height to bytes(it.folder) } + listOfNotNull(downloads.part(episodeId)))
            .maxByOrNull { it.second }?.first

    fun bytes(r: CachedRelease): Long = r.episodes.sumOf { bytes(it.folder) }

    /** Сборка для эмулятора: что сейчас на диске — в журнал, его читает проверка по отчётам (ReportsCheck). */
    fun trace(what: String) {
        if (!BuildConfig.EMULATOR) return
        val list = load().joinToString("; ") { r ->
            "${r.alias}: " + r.episodes.joinToString { e -> "${e.number}=${completeSegments(e.folder)}/${e.segments}${if (e.complete) " целиком" else ""} (${e.height}p, ${android.net.Uri.parse(e.folder).host})" }
        }
        Log.i("Prefetch", "$what | ${totalBytes() / 1_000_000} МБ | $list")
    }

    fun removeRelease(id: Int) {
        val r = load().firstOrNull { it.id == id } ?: return
        r.episodes.forEach { removeFolder(it.folder) }
        update { list -> list.filterNot { it.id == id } }
        thumbs.sweep()
    }

    fun removeEpisode(releaseId: Int, folder: String) {
        removeFolder(folder)
        update { list ->
            list.map { r -> if (r.id == releaseId) r.copy(episodes = r.episodes.filterNot { it.folder == folder }) else r }
                .filterNot { it.episodes.isEmpty() }
        }
        thumbs.sweep()
    }

    fun clearAll() {
        cache.keys.toList().forEach { runCatching { cache.removeResource(it) } }
        update { emptyList() }
        thumbs.sweep()
    }

    /**
     * Память кончается — Android сам стирает кеш приложений и никому об этом не говорит. Кеш Media3
     * узнаёт, только когда читает стёртый кусок, и до тех пор считает его скачанным: в «Памяти и кэше»
     * оставалась серия «0 %, 0 МБ», а «Авто» держалось качества, которого на диске уже нет. Забываем
     * стёртые куски ([forgetLost]); серия, от которой ничего не осталось, уходит из списка, неполная — уже не «целиком».
     * То же после пропажи питания: файлы есть, но записаны не до конца (у стёртого файла длина 0).
     */
    fun dropLost() {
        val list = load()
        if (list.isEmpty()) return
        forgetLost()
        if (list.onDisk() != list) update { it.onDisk() }
    }

    /** Список, каким он должен быть по тому, что на самом деле лежит на диске. */
    private fun List<CachedRelease>.onDisk() = map { r ->
        r.copy(episodes = r.episodes.mapNotNull { e ->
            val left = bytes(e.folder)
            when {
                left == 0L -> null
                e.complete && left < e.size -> e.copy(complete = false)
                else -> e
            }
        })
    }.filterNot { it.episodes.isEmpty() }

    /**
     * Уборка при запуске и раз в сутки: аниме, которое не включали 3 дня, и куски, которых нет
     * в списке (обрыв посреди записи, старая версия формата).
     */
    fun cleanup(now: Long = System.currentTimeMillis()) {
        load().filter { PrefetchRules.stale(it.lastWatchedMs, now) }.forEach { removeRelease(it.id) }
        dropLost()
        thumbs.sweep()
        if (!dir.exists()) return
        val folders = load().flatMap { r -> r.episodes.map { it.folder } }
        cache.keys.filter { k -> folders.none { k.startsWith(it) } }.forEach { runCatching { cache.removeResource(it) } }
    }

    // ── настройки и место ──

    val settings: Flow<PrefetchSettings> = context.appPrefs.data.map { p ->
        PrefetchSettings(
            mode = p[K.mode]?.let { runCatching { PrefetchMode.valueOf(it) }.getOrNull() } ?: PrefetchMode.Both,
            manualLimit = p[K.limit]?.takeIf { it > 0 },
        )
    }

    suspend fun setMode(m: PrefetchMode) = context.appPrefs.save { it[K.mode] = m.name }
    suspend fun setLimit(bytes: Long?) = context.appPrefs.save { it[K.limit] = bytes ?: 0L }

    /** Сколько весит обычная серия в этом качестве. */
    suspend fun perEpisode(height: Int): Long {
        val saved = context.appPrefs.data.first()
        return PrefetchSpace.episode(height, Quality.entries.mapNotNull { q -> saved[avgKey(q.height)]?.let { q.height to it } }.toMap())
    }

    /** Серия скачана целиком: её размер уточняет среднее для этого качества. */
    suspend fun recordSize(height: Int, bytes: Long) {
        if (bytes <= 0) return
        context.appPrefs.save {
            val n = it[avgCount(height)] ?: 0
            it[avgKey(height)] = PrefetchSpace.average(it[avgKey(height)], n, bytes)
            it[avgCount(height)] = (n + 1).coerceAtMost(20)
        }
    }

    suspend fun space(height: Int): SpaceInfo {
        val fs = StatFs(context.filesDir.path)
        val total = fs.totalBytes
        // Android 8+: свободное с учётом того, что система может освободить сама
        val free = runCatching {
            val sm = context.getSystemService(StorageManager::class.java)
            sm.getAllocatableBytes(sm.getUuidForPath(context.filesDir))
        }.getOrDefault(fs.availableBytes)
        val ours = totalBytes()
        val available = PrefetchSpace.available(total, free, ours)
        val s = settings.first()
        val limit = PrefetchSpace.limit(s.manualLimit, available)
        val perEpisode = perEpisode(height)
        val lowRam = context.getSystemService(ActivityManager::class.java)?.isLowRamDevice == true
        return SpaceInfo(total, free, ours, available, limit, perEpisode, height, PrefetchSpace.capacity(total, lowRam, available, limit, perEpisode))
    }

    private object K {
        val mode = stringPreferencesKey("prefetch_mode")
        val limit = longPreferencesKey("prefetch_limit")
    }

    private fun avgKey(h: Int) = longPreferencesKey("prefetch_avg_$h")
    private fun avgCount(h: Int) = intPreferencesKey("prefetch_avg_n_$h")

    private companion object {
        val json = Json { ignoreUnknownKeys = true }
    }
}
