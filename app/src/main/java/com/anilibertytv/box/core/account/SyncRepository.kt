package com.anilibertytv.box.core.account

import java.util.concurrent.ConcurrentHashMap
import com.anilibertytv.box.core.util.Freshness
import com.anilibertytv.box.core.util.isOnline
import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.anilibertytv.box.core.database.PendingDao
import com.anilibertytv.box.core.database.PendingTimecodeEntity
import com.anilibertytv.box.core.database.ProgressChange
import com.anilibertytv.box.core.database.ProgressRepository
import com.anilibertytv.box.core.database.Viewer
import com.anilibertytv.shared.account.AccountApi
import com.anilibertytv.shared.account.NotLoggedInException
import com.anilibertytv.shared.account.RemoteTimecode
import com.anilibertytv.shared.account.SessionExpiredException
import com.anilibertytv.shared.account.TimecodeMerge
import com.anilibertytv.shared.account.TimecodeQueue
import com.anilibertytv.shared.account.TimecodeUpload
import com.anilibertytv.shared.account.toUpload
import com.anilibertytv.shared.api.AniLibertyApi
import com.anilibertytv.shared.model.ReleaseDto
import com.anilibertytv.shared.player.PlaybackRules
import com.anilibertytv.shared.progress.LocalTimecode
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import io.ktor.client.plugins.ClientRequestException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.time.OffsetDateTime
import java.util.concurrent.TimeUnit

/**
 * Синхронизация прогресса с аккаунтом (PLAN §5.3, §3.8).
 *
 * - Плеер и меню эпизода пишут в Room ([ProgressRepository]); отсюда изменение попадает
 *   в очередь `pending_timecodes` и уходит на сервер пакетом через 30 с, сразу — при «просмотрено».
 *   Плеер дополнительно вызывает [flushSoon] на паузе, при выходе и смене эпизода.
 * - Без сети очередь ждёт; [SyncWorker] отправит её, когда сеть появится.
 * - История у каждого своя ([Viewer]): в аккаунт уходит только то, что смотрели в нём. Просмотр гостя
 *   и другого аккаунта остаётся у них.
 * - Из аккаунта: последние просмотры (история, страница 1) при запуске и на главной,
 *   прогресс релиза — при открытии релиза. Интерфейс всегда читает Room и никогда не ждёт сеть.
 */
class SyncRepository(
    private val context: Context,
    private val progress: ProgressRepository,
    private val pending: PendingDao,
    private val account: AccountApi,
    private val content: AniLibertyApi,
    private val session: SessionRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val flushLock = Mutex()
    private var scheduled: Job? = null
    private var leaving: Job? = null

    /** Прогресс получен из аккаунта: последние просмотры и по каждому аниме (releaseId). */
    private val recent = Freshness(PULL_INTERVAL_MS)
    private val pulled = ConcurrentHashMap<Int, Freshness>()

    /** Кто сейчас у телевизора; null — сессия сменилась, а записи прежнего ещё не переложены. */
    private val current: Flow<Int?> = combine(session.viewer, progress.current) { who, whose -> who.takeIf { it == whose } }.distinctUntilChanged()

    /** Аккаунт, в котором сейчас вошли; null — гость или сервер ещё не сказал, чей это вход. */
    private suspend fun account(): Int? = withTimeoutOrNull(SESSION_WAIT_MS) {
        current.first { it != null && it != Viewer.UNNAMED }
    }?.takeIf { it != Viewer.GUEST }

    /** Пока ждали сеть, вышли или вошли в другой аккаунт: чужое не отправляем и не записываем. */
    private fun still(owner: Int) = session.viewer.value == owner

    init {
        scope.launch { progress.changes.collect { runCatching { onChange(it) } } }
        scope.launch {
            current.collect { who ->
                // полученное для прежнего аккаунта про этот ничего не говорит
                recent.reset()
                pulled.clear()
                if (who != null && who > 0) scope.launch {
                    flush()
                    runCatching { pullRecent() }
                }
            }
        }
    }

    private suspend fun onChange(c: ProgressChange) {
        if (c.owner == Viewer.GUEST) return
        when (c) {
            is ProgressChange.Saved -> {
                enqueue(c.owner, c.items.map { it.toUpload() })
                progress.settle(c.owner)
                if (c.items.any { it.toUpload().watched }) flushSoon() else scheduleFlush()
            }
            is ProgressChange.Deleted -> {
                enqueueDeleted(c.owner, c.episodeIds)
                progress.settle(c.owner)
                scope.launch { flush() }
            }
            is ProgressChange.ReleaseReset -> {
                enqueueDeleted(c.owner, c.episodeIds)
                progress.settle(c.owner)
                scope.launch {
                    flush()
                    if (!still(c.owner)) return@launch
                    // серии, которые смотрели на другом устройстве, а здесь их не было
                    val remote = runCatching { account.releaseTimecodes(c.releaseId).map { it.episodeId } }.getOrDefault(emptyList())
                    val rest = remote - runCatching { progress.getAll(remote, c.owner).keys }.getOrDefault(remote.toSet())
                    if (rest.isNotEmpty()) { runCatching { enqueueDeleted(c.owner, rest) }; flush() }
                }
            }
        }
    }

    /**
     * Сброс прогресса идёт через ту же очередь, что и сам прогресс. Раньше удаление уходило одним
     * запросом: без сети он пропадал, и при следующей синхронизации сброшенное возвращалось.
     */
    private suspend fun enqueueDeleted(owner: Int, episodeIds: List<String>) {
        val now = System.currentTimeMillis()
        pending.upsert(episodeIds.map { PendingTimecodeEntity.deleted(owner, it, now) })
    }

    private suspend fun enqueue(owner: Int, items: List<TimecodeUpload>) {
        val now = System.currentTimeMillis()
        pending.upsert(items.map { PendingTimecodeEntity(owner, it.episodeId, it.time, it.watched, now) })
    }

    /** Отправка через 30 с после первого изменения: плеер пишет каждые 5 с, а сервер ждёт не чаще 10 с. */
    private fun scheduleFlush() {
        if (scheduled?.isActive == true) return
        scheduled = scope.launch {
            delay(FLUSH_DELAY_MS)
            flush()
        }
    }

    /** Отправить очередь сейчас, не дожидаясь 30 с (пауза, выход из плеера, смена эпизода). */
    fun flushSoon() {
        scheduled?.cancel()
        scope.launch {
            // плеер сохраняет в Room асинхронно: даём записи дойти до очереди
            delay(800)
            flush()
        }
    }

    /**
     * Отправляет очередь пакетами; больше 100 записей — пакет в минуту (лимит сервера 120).
     * false — не всё ушло: очередь ждёт сети.
     */
    suspend fun flush(): Boolean = flushLock.withLock {
        // процесс подняли только ради отправки ([SyncWorker]): токен ещё читается с диска
        val owner = account() ?: return@withLock !session.session.value.isUser
        // база не читается (нет места на диске) — попробуем в другой раз
        var all = runCatching { pending.all(owner) }.getOrNull() ?: return@withLock false
        // ждало долго (не было интернета): серию могли досмотреть с телефона — сначала узнаём,
        // иначе наше старое место легло бы поверх нового
        val old = System.currentTimeMillis() - TimecodeMerge.CLOCK_SLACK_MS
        if (all.any { !it.deleted && it.queuedAt < old }) {
            try {
                pullRecent()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // не ответил — своё место важнее
            }
            all = runCatching { pending.all(owner) }.getOrNull() ?: return@withLock false
        }
        if (all.isEmpty()) return@withLock true
        val sentAt = all.maxOf { it.queuedAt }
        val (deleted, saved) = all.partition { it.deleted }
        try {
            for (ids in deleted.map { it.episodeId }.chunked(TimecodeQueue.SAFE_BATCH)) {
                send(owner, ids, sentAt, { it }) { account.deleteTimecodes(it) }
            }
            for ((i, batch) in TimecodeQueue.batches(saved.map { TimecodeUpload(it.episodeId, it.time, it.watched) }).withIndex()) {
                if (i > 0) delay(BATCH_PAUSE_MS)
                send(owner, batch, sentAt, { it.episodeId }) { account.saveTimecodes(it) }
            }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: NotLoggedInException) {
            true
        } catch (e: SessionExpiredException) {
            true
        } catch (e: Exception) {
            SyncWorker.schedule(context)
            false
        }
    }

    /**
     * Один пакет. Запись, которую сервер не принимает (422), не держит остальные: пакет делим
     * пополам, пока она не останется одна, и выбрасываем её — завтра она не пройдёт тоже.
     * Серию, убранную с сайта, сервер принимает молча (200, проверено 2026-12-23).
     */
    private suspend fun <T> send(owner: Int, items: List<T>, sentAt: Long, id: (T) -> String, request: suspend (List<T>) -> Unit) {
        if (!still(owner)) return
        try {
            request(items)
        } catch (e: ClientRequestException) {
            if (e.response.status.value != REFUSED) throw e
            if (items.size > 1) {
                items.chunked((items.size + 1) / 2).forEach { send(owner, it, sentAt, id, request) }
                return
            }
        }
        pending.deleteSent(owner, items.map(id), sentAt)
    }

    /**
     * «Выйти» до конца, даже если зритель сразу ушёл с экрана: выход ждёт сеть до нескольких секунд,
     * и раньше вместе с экраном он отменялся — аккаунт оставался на приставке. Второе нажатие ждёт тот же выход.
     */
    suspend fun signOut() {
        val job = synchronized(this) {
            leaving?.takeIf { it.isActive } ?: scope.launch {
                flushBeforeSignOut()
                session.signOut()
            }.also { leaving = it }
        }
        job.join()
    }

    /**
     * Перед выходом отправляем, что успеем: сервер молчит или очередь большая (пакет в минуту) —
     * «Выйти» не ждёт. Неотправленное остаётся на устройстве и уйдёт, когда войдут в этот же аккаунт.
     */
    private suspend fun flushBeforeSignOut() {
        withTimeoutOrNull(SIGN_OUT_WAIT_MS) { runCatching { flush() } }
    }

    /** Последние просмотры аккаунта → «Продолжить просмотр» (раз в 2 мин, если не [force]). */
    suspend fun pullRecent(force: Boolean = true) {
        val owner = account() ?: return
        if (!force && recent.fresh()) return
        val now = System.currentTimeMillis()
        // что ждало отправки к началу запроса: пока идёт ответ, очередь могла уйти, а ответ — ещё старый
        val before = pending.ids(owner)
        val items = account.history(page = 1, limit = 40).data.filter { it.episode?.release != null }
        if (!still(owner)) return
        // не раньше ответа: без сети следующая попытка ждала бы 2 мин, хотя сеть уже вернулась
        recent.loaded()
        if (items.isEmpty()) return
        val local = progress.getAll(items.map { it.episodeId }, owner)
        val waiting = (before + pending.ids(owner)).toSet()
        // для досмотренных последних эпизодов нужен следующий: релизы с эпизодами — одним запросом
        val latest = items.groupBy { h -> h.episode!!.release!!.id }
            .mapValues { (_, l) -> l.maxBy { parseMs(it.updatedAt) ?: 0L } }
        val needNext = latest.filterValues { it.done }.keys
        val episodes = runCatching { content.releasesByIds(needNext, withEpisodes = true) }.getOrDefault(emptyList())
            .associate { it.id to PlaybackRules.ordered(it.episodes) }
        for (h in items) {
            val ep = h.episode ?: continue
            val rel = ep.release ?: continue
            val remote = RemoteTimecode(h.episodeId, h.time.toInt(), h.done, parseMs(h.updatedAt))
            val old = local[h.episodeId]
            if (!TimecodeMerge.remoteWins(old, remote, h.episodeId in waiting)) continue
            val list = episodes[rel.id].orEmpty()
            val next = list.getOrNull(list.indexOfFirst { it.id == ep.id } + 1).takeIf { list.any { it.id == ep.id } }
            val dur = ep.duration ?: old?.durationSec ?: 0
            keep(
                owner, old,
                LocalTimecode(
                    episodeId = h.episodeId,
                    releaseId = rel.id,
                    releaseAlias = rel.alias,
                    releaseName = rel.name.main,
                    poster = rel.poster?.best() ?: old?.poster,
                    episodeNumber = ep.number,
                    episodeName = ep.name,
                    preview = ep.preview?.best() ?: old?.preview,
                    positionSec = if (h.isWatched && dur > 0) dur else remote.positionSec,
                    durationSec = dur,
                    watched = h.done,
                    updatedAtMs = remote.updatedAtMs ?: now,
                    nextEpisodeId = next?.id ?: old?.nextEpisodeId,
                    nextEpisodeNumber = next?.number ?: old?.nextEpisodeNumber,
                ),
                h.episodeId in waiting, now,
            )
        }
    }

    /**
     * Перед запуском серии. Дальше могли досмотреть с телефона, а плеер, начав со старого места,
     * записал бы его поверх нового — и в аккаунт тоже. Спрашивали недавно — не ждём; сервер медлит или
     * сети ещё нет (телевизор только что включили) — ждём не дольше [waitMs]: серия важнее.
     */
    suspend fun beforePlay(release: ReleaseDto, waitMs: Long = PLAY_WAIT_MS) {
        withTimeoutOrNull(waitMs) {
            // открыли карточкой с главного экрана ТВ: вход ещё читается с диска
            if (!session.session.first { it !is Session.Unknown }.isUser) return@withTimeoutOrNull
            if (recent.fresh() || pulled[release.id]?.fresh() == true) return@withTimeoutOrNull
            while (!isOnline(context)) delay(200)
            try {
                pullRelease(release)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // не ответил — играем с места на приставке
            }
        }
    }

    /**
     * Записать пришедшее из аккаунта; ничего не изменилось — базу и экраны не трогаем. Наше место ждало
     * отправки ([waiting]) — больше не ждёт, если только после [askedAt] серию не включили снова.
     */
    private suspend fun keep(owner: Int, old: LocalTimecode?, new: LocalTimecode, waiting: Boolean, askedAt: Long) {
        if (waiting) pending.deleteSent(owner, listOf(new.episodeId), askedAt)
        val merged = TimecodeMerge.merged(old, new)
        if (merged != old) progress.saveFromAccount(merged, owner)
    }

    /** Прогресс эпизодов релиза из аккаунта (страница релиза, «Все эпизоды»): один запрос. */
    suspend fun pullRelease(release: ReleaseDto) {
        if (release.episodes.isEmpty()) return
        val owner = account() ?: return
        val now = System.currentTimeMillis()
        val before = pending.ids(owner)
        val views = account.releaseTimecodes(release.id)
        if (!still(owner)) return
        pulled.getOrPut(release.id) { Freshness(PULL_INTERVAL_MS) }.loaded()
        if (views.isEmpty()) return
        val eps = PlaybackRules.ordered(release.episodes)
        val local = progress.getAll(views.map { it.episodeId }, owner)
        val waiting = (before + pending.ids(owner)).toSet()
        for (v in views) {
            val i = eps.indexOfFirst { it.id == v.episodeId }
            if (i < 0) continue
            val ep = eps[i]
            // на сайте остановились на последних титрах — досмотрена, как и у нас
            val done = v.isWatched || PlaybackRules.isWatched(v.time.toInt(), ep.duration ?: 0, ep.ending)
            val remote = RemoteTimecode(v.episodeId, v.time.toInt(), done, parseMs(v.updatedAt))
            val old = local[v.episodeId]
            if (!TimecodeMerge.remoteWins(old, remote, v.episodeId in waiting)) continue
            val dur = ep.duration ?: old?.durationSec ?: 0
            val next = eps.getOrNull(i + 1)
            keep(
                owner, old,
                LocalTimecode(
                    episodeId = ep.id,
                    releaseId = release.id,
                    releaseAlias = release.alias,
                    releaseName = release.name.main,
                    poster = release.poster?.best(),
                    episodeNumber = ep.number,
                    episodeName = ep.name,
                    preview = ep.preview?.best(),
                    positionSec = if (v.isWatched && dur > 0) dur else remote.positionSec,
                    durationSec = dur,
                    watched = done,
                    updatedAtMs = remote.updatedAtMs ?: now,
                    nextEpisodeId = next?.id,
                    nextEpisodeNumber = next?.number,
                ),
                v.episodeId in waiting, now,
            )
        }
    }

    companion object {
        const val FLUSH_DELAY_MS = 30_000L
        const val BATCH_PAUSE_MS = 60_000L
        const val PULL_INTERVAL_MS = 120_000L
        private const val PLAY_WAIT_MS = 2_000L
        /** Телевизор просыпается: Wi-Fi подключается через несколько секунд после экрана. */
        const val WAKE_WAIT_MS = 5_000L
        private const val SESSION_WAIT_MS = 10_000L
        private const val SIGN_OUT_WAIT_MS = 5_000L
        /** «Такое не приму»: повторять без толку. 404 и прочее — сбой на той стороне: очередь ждёт. */
        private const val REFUSED = 422

        fun parseMs(iso: String?): Long? =
            iso?.let { runCatching { OffsetDateTime.parse(it).toInstant().toEpochMilli() }.getOrNull() }
    }
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface SyncEntryPoint {
    fun sync(): SyncRepository
}

/** Отправка очереди таймкодов, когда появится сеть (приложение может быть уже закрыто). */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val sync = EntryPointAccessors.fromApplication(applicationContext, SyncEntryPoint::class.java).sync()
        return if (sync.flush() || runAttemptCount >= MAX_ATTEMPTS) Result.success() else Result.retry()
    }

    companion object {
        private const val NAME = "timecodes-sync"
        private const val MAX_ATTEMPTS = 8

        fun schedule(context: Context) {
            val req = OneTimeWorkRequestBuilder<SyncWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setInitialDelay(30, TimeUnit.SECONDS)
                .build()
            runCatching { WorkManager.getInstance(context).enqueueUniqueWork(NAME, ExistingWorkPolicy.KEEP, req) }
        }
    }
}
