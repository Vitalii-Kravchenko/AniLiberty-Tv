package com.anilibertytv.box.feature.player

import android.content.Context
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import com.anilibertytv.box.core.datastore.UiPrefs
import com.anilibertytv.box.core.diag.AppLog
import com.anilibertytv.box.core.designsystem.AppMotion
import com.anilibertytv.box.core.util.DeviceProfile
import com.anilibertytv.box.core.prefetch.EpisodeStore
import com.anilibertytv.shared.prefetch.HlsPlaylist
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Миниатюры перемотки для серий, скачанных целиком (§14.1 п.8): следующая из «Серий заранее» и скачанные
 * вручную. Кадры сохраняются рядом с серией, и при её просмотре — без интернета тоже — они готовы сразу.
 *
 * Работает, только пока приложение на экране, по одному кадру с паузами. Идёт серия — после её собственных
 * кадров и пока у неё есть запас; иначе — когда пульт не трогали [IDLE_MS]: листать это не мешает.
 */
@OptIn(UnstableApi::class)
@Singleton
class PreviewMaker @Inject constructor(
    @ApplicationContext private val context: Context,
    private val store: EpisodeStore,
    private val prefs: UiPrefs,
    private val motion: AppMotion,
    okHttp: OkHttpClient,
    private val log: AppLog,
) {
    /** Открытый плеер: его серию готовит он сам, а можно ли заниматься другими, решает [quiet]. */
    class Host(val owner: Any, val episodeId: String, val releaseId: Int?, val quiet: () -> Boolean)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val files = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private val memMb = DeviceProfile.of(context).totalMemMb
    private val host = MutableStateFlow<Host?>(null)
    /** Начало серии декодер читает всегда; нет его на диске — берётся из сети (256 КБ). */
    private val network = OkHttpDataSource.Factory(okHttp.newBuilder().cache(null).build())
    private var job: Job? = null
    private var touchedAt = SystemClock.elapsedRealtime()

    /** Готовы целиком или не достаются: до перезапуска приложения к ним не возвращаемся. */
    private val finished = HashSet<String>()

    fun attach(h: Host) { host.value = h }

    fun detach(owner: Any) { if (host.value?.owner === owner) host.value = null }

    /** Нажали кнопку пульта. */
    fun touched() { touchedAt = SystemClock.elapsedRealtime() }

    suspend fun load(episodeId: String): Map<Long, ByteArray> = withContext(files.coroutineContext.minusKey(Job)) { store.thumbs.load(episodeId).frames }

    /** Сохранить кадры; false — серии на диске нет, хранить их незачем. */
    fun save(episodeId: String, frames: Map<Long, ByteArray>, whole: Boolean): Boolean {
        if (!store.thumbs.wanted(episodeId)) return false
        files.launch { store.thumbs.add(episodeId, frames, whole) }
        return true
    }

    fun start() {
        if (job?.isActive == true) return
        touched()
        job = scope.launch {
            // запуску приложения не мешаем: список серий на диске читается позже
            delay(START_MS)
            val on = combine(prefs.player.map { it.seekPreview }.distinctUntilChanged(), motion.mode) { pref, mode -> SeekPreviewRule.enabled(pref, memMb, mode) }
            combine(on, host, store.releases, store.downloads.releases) { enabled, h, _, _ -> h.takeIf { enabled } to enabled }
                .map { (h, enabled) -> if (enabled) store.onDisk(h?.releaseId).filter { it.episodeId != h?.episodeId } else emptyList() }
                .distinctUntilChanged()
                .flowOn(Dispatchers.IO)
                .collectLatest { list ->
                    // серию удалили и скачали снова — кадры тоже нужны снова
                    finished.retainAll(list.map { it.episodeId }.toSet())
                    list.forEach { make(it) }
                }
        }
    }

    /** Приложение ушло с экрана. */
    fun stop() {
        job?.cancel()
        job = null
    }

    private fun quiet(): Boolean = host.value.let { h -> if (h != null) h.quiet() else SystemClock.elapsedRealtime() - touchedAt >= IDLE_MS }

    private suspend fun make(e: EpisodeStore.OnDisk) {
        if (e.episodeId in finished) return
        val (text, whole) = withContext(Dispatchers.IO) { store.savedPlaylist(e.playlist) to store.thumbs.load(e.episodeId).whole }
        if (whole || text == null) { finished += e.episodeId; return }
        while (!quiet()) delay(CHECK_MS)
        val bytes = text.encodeToByteArray()
        val video = store.playerSource(network)
        // опенинг, который пропускается сам, не скачан: ради кадров из сети его не берём
        val onDisk = withContext(Dispatchers.IO) { HlsPlaylist.parse(text, e.playlist).filter { store.isComplete(HlsPlaylist.key(it.url)) } }
        val work = SupervisorJob(kotlin.coroutines.coroutineContext.job)
        val frames = SeekPreviews(
            e.playlist, CoroutineScope(scope.coroutineContext + work),
            load = { onDisk },
            open = { MediaFrames(context, e.playlist, { ByteArrayDataSource(bytes) }, video::createDataSource) },
            position = { 0 }, quiet = ::quiet, show = {},
            log = { log.i("player", "серия на диске, $it") },
            saved = { load(e.episodeId) }, save = { f, all -> save(e.episodeId, f, all) },
        )
        try {
            frames.start()
            while (!frames.done && frames.gaveUp < GIVE_UP) {
                delay(CHECK_MS)
                // занялись другим — и декодер не держим
                if (quiet()) frames.start() else frames.pause()
            }
            finished += e.episodeId
        } finally {
            frames.close()
            work.cancel()
        }
    }

    private companion object {
        const val START_MS = 10_000L
        const val IDLE_MS = 10_000L
        const val CHECK_MS = 1_000L
        const val GIVE_UP = 3
    }
}
