package com.anilibertytv.box.core.prefetch

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceUtil
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheKeyFactory
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import com.anilibertytv.shared.prefetch.HlsPlaylist
import java.io.File

/**
 * Куски серий на диске: кеш Media3 в своей папке. Сам ничего не вытесняет — что удалять, решает
 * хозяин: «Серии заранее» ([EpisodeStore]) или скачанное вручную ([DownloadStore]).
 */
@OptIn(UnstableApi::class)
open class SegmentCache(protected val context: Context, protected val dir: File) {
    /** Создаётся при первом обращении: запуск приложения кеш серий не задерживает. */
    val cache: SimpleCache by lazy { SimpleCache(dir, NoOpCacheEvictor(), StandaloneDatabaseProvider(context)) }

    /** Ключ сегмента — адрес без подписи и параметров (§5.5). */
    val keys = CacheKeyFactory { spec -> spec.key ?: HlsPlaylist.key(spec.uri.toString()) }

    /** Что на диске — с диска, остальное из [upstream]; в кеш ничего не пишет. */
    fun reading(upstream: DataSource.Factory?): DataSource.Factory = CacheDataSource.Factory()
        .setCache(cache)
        .setCacheKeyFactory(keys)
        .setUpstreamDataSourceFactory(upstream)
        .setCacheWriteDataSinkFactory(null)
        .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)

    /** Сегмент целиком в этой папке. */
    fun holds(key: String): Boolean {
        val length = ContentMetadata.getContentLength(cache.getContentMetadata(key))
        return length > 0 && cache.isCached(key, 0, length)
    }

    // ── плейлист серии ──

    /**
     * Плейлист лежит рядом с сегментами, в папке серии, и удаляется вместе с ними. Без него скачанная
     * серия без интернета не открывалась: сегменты на диске, а их список — только в сети.
     */
    fun savePlaylist(url: String, text: String) {
        val key = HlsPlaylist.key(url)
        if (holds(key)) return
        runCatching {
            val source = CacheDataSource(cache, ByteArrayDataSource(text.encodeToByteArray()))
            CacheWriter(source, DataSpec.Builder().setUri(url).setKey(key).build(), null, null).cache()
        }
    }

    protected fun readPlaylist(url: String): String? {
        val key = HlsPlaylist.key(url)
        if (!holds(key)) return null
        return runCatching {
            val source = CacheDataSource.Factory().setCache(cache).setCacheKeyFactory(keys).setCacheWriteDataSinkFactory(null).createDataSource()
            try {
                source.open(DataSpec.Builder().setUri(url).setKey(key).build())
                DataSourceUtil.readToEnd(source).decodeToString()
            } finally {
                source.close()
            }
        }.getOrNull()
    }

    /** Адрес сохранённого плейлиста серии по её папке. */
    protected fun playlistKey(folder: String): String? = cache.keys.firstOrNull { it.startsWith(folder) && !isVideo(it) }

    // ── байты на диске ──

    private fun isVideo(key: String) = !key.endsWith(".m3u8")

    /** Сколько сегментов папки серии уже целиком на диске. */
    fun completeSegments(folder: String): Int = cache.keys.count { it.startsWith(folder) && isVideo(it) && holds(it) }

    /** Видео серии на диске; плейлист не в счёт: остался он один — серии нет. */
    fun bytes(folder: String): Long = cache.keys.filter { it.startsWith(folder) && isVideo(it) }.sumOf { cache.getCachedBytes(it, 0, Long.MAX_VALUE) }

    /** Всё, что занимает папка (без чтения кеша, если он ещё не создан и папки нет). */
    fun totalBytes(): Long = if (!dir.exists()) 0 else cache.cacheSpace

    fun removeFolder(folder: String) {
        cache.keys.filter { it.startsWith(folder) }.forEach { runCatching { cache.removeResource(it) } }
    }

    /**
     * Кеш Media3 узнаёт, что файл стёрли или что после пропажи питания он записан не до конца (длина
     * не та), только когда читает его, и до тех пор считает кусок скачанным. Забываем такие куски.
     */
    protected fun forgetLost() {
        cache.keys.toList().forEach { key ->
            cache.getCachedSpans(key).filter { s -> s.file?.let { it.length() != s.length } == true }.forEach { runCatching { cache.removeSpan(it) } }
        }
    }
}
