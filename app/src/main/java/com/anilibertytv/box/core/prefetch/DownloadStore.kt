package com.anilibertytv.box.core.prefetch

import android.content.Context
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import com.anilibertytv.box.BuildConfig
import com.anilibertytv.box.feature.release.ReleaseSnapshot
import com.anilibertytv.shared.api.ApiJson
import com.anilibertytv.shared.image.ImageUrlResolver
import com.anilibertytv.shared.model.ReleaseDto
import com.anilibertytv.shared.prefetch.HlsPlaylist
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import java.io.File
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

/** Серия, которую поставили на загрузку: ещё в очереди, скачивается или уже целиком на диске. */
@Serializable
data class DownloadedEpisode(
    val id: String,
    val number: String,
    val height: Int,
    /** Адрес плейлиста выбранного качества: по нему же — папка её кусков. */
    val url: String,
    val segments: Int = 0,
    val done: Int = 0,
    val complete: Boolean = false,
    /** Сколько байт было, когда серию докачали: стало меньше — файлы повреждены. */
    val size: Long = 0,
    /** Сколько места обещано серии, пока она не скачана. */
    val estimate: Long = 0,
    val addedMs: Long = 0,
    /** Согласились качать и по лимитной сети. */
    val metered: Boolean = false,
) {
    val folder: String get() = HlsPlaylist.folder(url)
    val percent: Int get() = if (complete) 100 else if (segments <= 0) 0 else (done * 100 / segments).coerceIn(0, 99)
}

@Serializable
data class DownloadedRelease(
    val id: Int,
    val alias: String,
    val name: String,
    val poster: String? = null,
    val episodes: List<DownloadedEpisode> = emptyList(),
) {
    val key: String get() = alias.ifEmpty { id.toString() }
    val complete: List<DownloadedEpisode> get() = episodes.filter { it.complete }
}

/**
 * Серии, скачанные вручную (§5.6). Лежат в `noBackupFilesDir/downloads`, а не в папке кеша: оттуда Android
 * стирает файлы сам, а скачанное человеком удаляет только человек. Рядом — страница каждого аниме
 * (описание, список серий) и её картинки: без интернета она открывается целиком.
 */
@OptIn(UnstableApi::class)
@Singleton
class DownloadStore @Inject constructor(@ApplicationContext context: Context) :
    SegmentCache(context, File(context.noBackupFilesDir, "downloads/video")) {
    private val home = File(context.noBackupFilesDir, "downloads")
    private val indexFile = File(home, "index.json")
    private val lock = Any()

    /** Миниатюры перемотки — и для скачанного вручную, и для «Серий заранее»: серия переходит от одних к другим. */
    val thumbs = ThumbStore(File(home, "thumbs")).also { it.owner { load().flatMap { r -> r.episodes.map { e -> e.id } } } }

    private val _releases = MutableStateFlow<List<DownloadedRelease>>(emptyList())
    val releases: StateFlow<List<DownloadedRelease>> = _releases.asStateFlow()
    private var loaded = false

    fun load(): List<DownloadedRelease> = synchronized(lock) {
        if (!loaded) {
            loaded = true
            _releases.value = runCatching { ApiJson.decodeFromString<List<DownloadedRelease>>(indexFile.readText()) }.getOrDefault(emptyList())
        }
        _releases.value
    }

    fun update(f: (List<DownloadedRelease>) -> List<DownloadedRelease>) = synchronized(lock) {
        val before = load()
        val next = f(before)
        if (next == before) return@synchronized
        _releases.value = next
        write(indexFile, ApiJson.encodeToString(next))
    }

    /** Запись через соседний файл: пропало питание — останется прежний, а не половина нового. */
    private fun write(file: File, text: String) {
        runCatching {
            file.parentFile?.mkdirs()
            val tmp = File(file.path + ".tmp")
            tmp.outputStream().use { it.write(text.encodeToByteArray()); it.fd.sync() }
            tmp.renameTo(file)
        }
    }

    fun edit(episodeId: String, f: (DownloadedEpisode) -> DownloadedEpisode) = update { list ->
        list.map { r -> if (r.episodes.none { it.id == episodeId }) r else r.copy(episodes = r.episodes.map { if (it.id == episodeId) f(it) else it }) }
    }

    /** Есть ли хоть одна скачанная или поставленная на загрузку серия. */
    fun any(): Boolean = load().isNotEmpty()

    fun has(releaseId: Int): Boolean = load().any { it.id == releaseId }

    fun find(episodeId: String): DownloadedEpisode? = load().firstNotNullOfOrNull { r -> r.episodes.firstOrNull { it.id == episodeId } }

    fun release(idOrAlias: String): DownloadedRelease? = load().firstOrNull { it.alias == idOrAlias || it.id.toString() == idOrAlias }

    fun isComplete(key: String): Boolean = any() && holds(key)

    fun completeHeight(episodeId: String): Int? = find(episodeId)?.takeIf { it.complete }?.height

    /** Серия идёт с диска целиком: скачана, и в том же качестве, что играет. */
    fun plays(episodeId: String?, height: Int?): Boolean = episodeId != null && height != null && completeHeight(episodeId) == height

    /** Качество и сколько байт серии уже есть — пока она не скачана целиком. */
    fun part(episodeId: String): Pair<Int, Long>? = find(episodeId)?.let { it.height to bytes(it.folder) }

    fun savedPlaylist(url: String): String? = if (any()) readPlaylist(url) else null

    /** Плейлист серии, которая скачана целиком. */
    fun wholePlaylist(url: String): String? =
        if (load().any { r -> r.episodes.any { it.complete && HlsPlaylist.key(it.url) == HlsPlaylist.key(url) } }) readPlaylist(url) else null

    /** Плейлист устарел (сервер переложил файлы): забываем его, чтобы взять новый. */
    fun forgetPlaylist(url: String) {
        runCatching { cache.removeResource(HlsPlaylist.key(url)) }
    }

    fun removeEpisode(episodeId: String) {
        val folder = find(episodeId)?.folder
        update { list -> list.map { r -> r.copy(episodes = r.episodes.filterNot { it.id == episodeId }) }.filterNot { it.episodes.isEmpty() } }
        if (folder != null) removeFolder(folder)
        thumbs.sweep()
        dropPages()
    }

    /** Страницы и картинки аниме, у которых скачанного не осталось. */
    private fun dropPages() {
        val ids = load().map { it.id.toString() }.toSet()
        pages.listFiles()?.filter { it.nameWithoutExtension !in ids }?.forEach { it.delete() }
        val gone = pictures.listFiles()?.filter { it.name !in ids }.orEmpty()
        gone.forEach { it.deleteRecursively() }
        if (gone.isNotEmpty()) synchronized(lock) { images = listImages() }
    }

    /**
     * При запуске: после пропажи питания файл бывает записан не до конца. Серия, у которой что-то
     * пропало, докачивается. Куски, которых нет в списке, — удалённая серия, стереть которую не успели.
     */
    fun repair() {
        load()
        if (!dir.exists()) return
        forgetLost()
        load().flatMap { it.episodes }.forEach { e ->
            val done = completeSegments(e.folder)
            val whole = e.complete && done >= e.segments && bytes(e.folder) >= e.size
            if (whole != e.complete || done != e.done) edit(e.id) { it.copy(complete = whole, done = done) }
        }
        val folders = load().flatMap { r -> r.episodes.map { it.folder } }
        cache.keys.filter { k -> folders.none { k.startsWith(it) } }.forEach { runCatching { cache.removeResource(it) } }
        dropPages()
    }

    // ── страница аниме ──

    private val pages = File(home, "pages")

    fun savePage(page: ReleaseSnapshot) = write(File(pages, "${page.release.id}.json"), ApiJson.encodeToString(ReleaseSnapshot.serializer(), page))

    /** Когда страницу сохранили в последний раз; 0 — её нет. */
    fun pageStamp(releaseId: Int): Long = File(pages, "$releaseId.json").lastModified()

    fun page(idOrAlias: String): ReleaseSnapshot? {
        val r = release(idOrAlias) ?: return null
        return runCatching { ApiJson.decodeFromString(ReleaseSnapshot.serializer(), File(pages, "${r.id}.json").readText()) }.getOrNull()
    }

    // ── картинки ──

    private val pictures = File(home, "images")
    @Volatile private var images: Map<String, File>? = null

    /** Картинка скачанного аниме, если она сохранена. Адрес сервера не важен: зеркало могло смениться. */
    fun image(url: String): File? = if (images().isEmpty()) null else images()[name(url)]

    /** Список картинок уже прочитан: [image] в диск не ходит, и её можно спрашивать с главного потока. */
    val imagesReady: Boolean get() = images != null

    private fun images(): Map<String, File> = images ?: synchronized(lock) { images ?: listImages().also { images = it } }

    private fun listImages(): Map<String, File> =
        pictures.listFiles().orEmpty().flatMap { it.listFiles().orEmpty().toList() }.filterNot { it.name.endsWith(".tmp") }.associateBy { it.name }

    /** Чего из картинок страницы ещё нет. */
    fun missingImages(page: ReleaseSnapshot): List<String> = imagesOf(page).filter { image(it) == null }

    fun saveImage(releaseId: Int, url: String, bytes: ByteArray) {
        val file = File(pictures, "$releaseId/${name(url)}")
        file.parentFile?.mkdirs()
        val tmp = File(file.path + ".tmp")
        tmp.writeBytes(bytes)
        if (tmp.renameTo(file)) synchronized(lock) { images = images() + (file.name to file) }
    }

    fun imageBytes(): Long = pictures.walkTopDown().filter { it.isFile }.sumOf { it.length() } + thumbs.bytes(load().flatMap { r -> r.episodes.map { it.id } })

    private fun name(url: String): String {
        val path = url.substringAfter("://").substringAfter('/').substringBefore('?')
        return MessageDigest.getInstance("SHA-1").digest(path.encodeToByteArray()).joinToString("") { "%02x".format(it) }
    }

    /** Сборка для эмулятора: что скачано — в журнал, его читает проверка (ReportsDownload). */
    fun trace(what: String) {
        if (!BuildConfig.EMULATOR) return
        val list = load().joinToString("; ") { r ->
            "${r.alias}: " + r.episodes.joinToString { e -> "${e.number}=${e.done}/${e.segments}${if (e.complete) " целиком" else ""} (${e.height}p)" }
        }
        Log.i("Download", "$what | ${totalBytes() / 1_000_000} МБ | $list")
    }

    companion object {
        /** Кадры серий — не больше стольких: у «Ван-Писа» их больше тысячи. */
        private const val MAX_STILLS = 120

        /** Всё, что рисует страница аниме: постер, фон, кадры серий, постеры франшизы и «Похожих». */
        fun imagesOf(page: ReleaseSnapshot): List<String> {
            val r = page.release
            val cover = r.backgroundCovers.firstOrNull { !it.preview.isNullOrBlank() }
            val stills = r.episodes.mapNotNull { it.preview?.best() }.take(MAX_STILLS)
            fun poster(x: ReleaseDto?) = x?.poster?.best()
            return (listOf(r.poster?.best(), r.poster?.small(), cover?.preview, cover?.thumbnail, r.episodes.lastOrNull()?.preview?.best()) + stills +
                page.franchise?.releases.orEmpty().map { poster(it.release) } + page.similar.map(::poster))
                .mapNotNull { ImageUrlResolver.resolve(it) }.distinct()
        }
    }
}
