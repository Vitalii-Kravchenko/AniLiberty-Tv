package com.anilibertytv.box.core.prefetch

import android.content.Context
import android.net.ConnectivityManager
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.okhttp.OkHttpDataSource
import com.anilibertytv.box.BuildConfig
import com.anilibertytv.box.core.datastore.UiPrefs
import com.anilibertytv.box.core.diag.AppLog
import com.anilibertytv.box.core.player.PlaybackQuality
import com.anilibertytv.shared.api.ApiConfig
import com.anilibertytv.shared.model.EpisodeDto
import com.anilibertytv.shared.prefetch.HlsPlaylist
import com.anilibertytv.shared.prefetch.HlsSegment
import com.anilibertytv.shared.prefetch.PrefetchMode
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import okhttp3.OkHttpClient
import okhttp3.Request
import kotlinx.coroutines.isActive
import com.anilibertytv.box.core.diag.DiagQuiet
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext

/** Что подготовить для быстрого старта (§14 п.2): сегмент и сколько байт (null — целиком). */
data class WarmPlan(val segment: HlsSegment, val bytes: Long?)

object WarmupRules {
    /** Начало серии: хватит первых 2 МБ — это 3–5 с 1080p, плееру для старта нужно 2,5 с. */
    const val HEAD_BYTES = 2L * 1024 * 1024

    /** Сколько подготовленных начал держим на диске, кроме скачанного «Сериями заранее». */
    const val KEEP = 4

    /**
     * Сегмент, с которого плеер начнёт: тот, где место просмотра. Если место ближе 2 с к началу
     * сегмента — только его начало, иначе сегмент целиком: плеер читает его с самого начала.
     */
    fun plan(segments: List<HlsSegment>, startMs: Long): WarmPlan? {
        if (segments.isEmpty()) return null
        val seg = segments.firstOrNull { startMs < it.startMs + it.durationMs } ?: return null
        return WarmPlan(seg, if (startMs - seg.startMs <= 2_000) HEAD_BYTES else null)
    }
}

/**
 * Быстрый старт серии (§14 п.2), как предзагрузка у YouTube: пока открыта страница аниме, для
 * кнопки «Смотреть» / «Продолжить» заранее открывается соединение с видеосервером и на диск
 * ложатся первые секунды серии — в тот же кеш, из которого читает плеер (§5.5). Нажали — плеер
 * стартует с диска, без ожидания сети. Не нажали — кусок удалится: держим не больше [WarmupRules.KEEP],
 * а остальные «обрывки» убирает уборка при запуске (EpisodeStore.cleanup).
 */
@OptIn(UnstableApi::class)
@Singleton
class PlaybackWarmup @Inject constructor(
    @ApplicationContext private val context: Context,
    private val store: EpisodeStore,
    private val prefs: UiPrefs,
    private val log: AppLog,
    okHttp: OkHttpClient,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val http = okHttp.newBuilder().cache(null).build()
    private val upstream = OkHttpDataSource.Factory(http).setUserAgent(ApiConfig.userAgent(BuildConfig.VERSION_NAME))
    private var job: Job? = null
    private var last: String? = null
    private val warmed = ArrayDeque<String>()

    /** Подготовить старт [ep] с [startSec]. Повторный вызов для того же места ничего не делает. */
    fun warm(ep: EpisodeDto, startSec: Int) {
        val id = "${ep.id}@$startSec"
        synchronized(this) {
            if (id == last) return
            last = id
            job?.cancel()
            job = scope.launch { run(ep, startSec) }
        }
    }

    /**
     * Начали смотреть или ушли со страницы: дальше качает сам плеер, а вдвоём они тянули бы одно и то же.
     * Что успело лечь на диск, плеер возьмёт оттуда.
     */
    fun stop() = synchronized(this) {
        // не доготовили — вернутся на страницу, начнём снова
        if (job?.isActive == true) last = null
        job?.cancel()
        job = null
    }

    private suspend fun run(ep: EpisodeDto, startSec: Int) {
        try {
            val q = PlaybackQuality.pick(ep, prefs.playerNow().quality, store.completeHeight(ep.id)) { PlaybackQuality.auto(context) } ?: return
            val url = q.url(ep) ?: return
            // плейлист: заодно открывается соединение (TLS, HTTP/2), его потом возьмёт плеер
            val text = runInterruptible {
                http.newCall(Request.Builder().url(url).header("User-Agent", ApiConfig.userAgent(BuildConfig.VERSION_NAME)).tag(DiagQuiet::class.java, DiagQuiet).build()).execute().use { r ->
                    if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
                    r.body.string()
                }
            }
            // серию скачала прошлая версия, которая плейлист не сохраняла, — дополняем, пока сеть есть
            if (store.has(url)) store.savePlaylist(url, text)
            // на диск — только если «Серии заранее» не выключены и сеть не лимитная
            if (store.settings.first().mode == PrefetchMode.Off || restricted()) return
            val plan = WarmupRules.plan(HlsPlaylist.parse(text, url), startSec * 1000L) ?: return
            val key = HlsPlaylist.key(plan.segment.url)
            if (store.isComplete(key)) return
            val spec = DataSpec.Builder().setUri(plan.segment.url).setKey(key).setLength(plan.bytes ?: C.LENGTH_UNSET.toLong()).build()
            val source = CacheDataSource.Factory().setCache(store.cache).setCacheKeyFactory(store.keys).setUpstreamDataSourceFactory(upstream).createDataSource()
            val writer = CacheWriter(source, spec, null, null)
            val handle = coroutineContext.job.invokeOnCompletion { writer.cancel() }
            try {
                runInterruptible { writer.cache() }
            } finally {
                handle.dispose()
                // и начатое тоже: иначе обрывки копились бы до следующего запуска
                remember(key)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // ушли со страницы релиза: поток прерван (InterruptedIOException) — это не сбой
            if (!coroutineContext.isActive) return
            // не вышло (сервер видео не ответил вовремя) — плеер просто начнёт из сети, как раньше
            log.i("warmup", "быстрый старт не успел: ${e.javaClass.simpleName}")
        }
    }

    /** Лишние подготовленные начала удаляются, если «Серии заранее» их не забрали себе. */
    private fun remember(key: String) {
        val drop = synchronized(this) {
            warmed.remove(key)
            warmed.addLast(key)
            buildList { while (warmed.size > WarmupRules.KEEP) add(warmed.removeFirst()) }
        }
        if (drop.isEmpty()) return
        val kept = store.load().flatMap { r -> r.episodes.map { it.folder } }
        drop.filter { k -> kept.none { k.startsWith(it) } }.forEach { runCatching { store.cache.removeResource(it) } }
    }

    private fun restricted(): Boolean = runCatching {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        cm.isActiveNetworkMetered || cm.restrictBackgroundStatus == ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED
    }.getOrDefault(true)
}
