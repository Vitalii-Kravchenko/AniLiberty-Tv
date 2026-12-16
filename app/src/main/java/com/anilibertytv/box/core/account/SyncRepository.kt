package com.anilibertytv.box.core.account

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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.OffsetDateTime
import java.util.concurrent.TimeUnit

/**
 * Синхронизация прогресса с аккаунтом (PLAN §5.3, §3.8).
 *
 * - Плеер и меню эпизода пишут в Room ([ProgressRepository]); отсюда изменение попадает
 *   в очередь `pending_timecodes` и уходит на сервер пакетом через 30 с, сразу — при «просмотрено».
 *   Плеер дополнительно вызывает [flushSoon] на паузе, при выходе и смене эпизода.
 * - Без сети очередь ждёт; [SyncWorker] отправит её, когда сеть появится.
 * - После входа прогресс гостя отправляется в аккаунт (слияние «новее побеждает»).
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
    @Volatile private var lastPullMs = 0L

    private val isUser: Boolean get() = session.session.value.isUser

    init {
        scope.launch { progress.changes.collect { runCatching { onChange(it) } } }
        scope.launch {
            session.onSignedIn.collect { fresh ->
                if (fresh) runCatching { transferGuest() }
                flush()
                runCatching { pullRecent() }
            }
        }
        scope.launch {
            // вышли или сессия закончилась: неотправленное остаётся в прогрессе на устройстве
            // и уйдёт в аккаунт при следующем входе как прогресс гостя
            session.session.collect { if (it is Session.Guest) pending.clear() }
        }
    }

    private suspend fun onChange(c: ProgressChange) {
        if (!isUser) return
        when (c) {
            is ProgressChange.Saved -> {
                enqueue(c.items.map { it.toUpload() })
                if (c.items.any { it.toUpload().watched }) flushSoon() else scheduleFlush()
            }
            is ProgressChange.Deleted -> {
                pending.delete(c.episodeIds)
                account.deleteTimecodes(c.episodeIds)
            }
            is ProgressChange.ReleaseReset -> {
                pending.delete(c.episodeIds)
                val remote = runCatching { account.releaseTimecodes(c.releaseId).map { it.episodeId } }.getOrDefault(emptyList())
                account.deleteTimecodes((c.episodeIds + remote).distinct())
            }
        }
    }

    private suspend fun enqueue(items: List<TimecodeUpload>) {
        val now = System.currentTimeMillis()
        pending.upsert(items.map { PendingTimecodeEntity(it.episodeId, it.time, it.watched, now) })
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

    /** Отправляет очередь пакетами; больше 100 записей — пакет в минуту (лимит сервера 120). */
    suspend fun flush() = flushLock.withLock {
        if (!isUser) return@withLock
        val all = pending.all()
        if (all.isEmpty()) return@withLock
        val sentAt = all.maxOf { it.queuedAt }
        val batches = TimecodeQueue.batches(all.map { TimecodeUpload(it.episodeId, it.time, it.watched) })
        for ((i, batch) in batches.withIndex()) {
            if (i > 0) delay(BATCH_PAUSE_MS)
            try {
                account.saveTimecodes(batch)
                pending.deleteSent(batch.map { it.episodeId }, sentAt)
            } catch (e: CancellationException) {
                throw e
            } catch (e: NotLoggedInException) {
                return@withLock
            } catch (e: SessionExpiredException) {
                return@withLock
            } catch (e: Exception) {
                SyncWorker.schedule(context)
                return@withLock
            }
        }
    }

    /** После входа: прогресс гостя, который новее аккаунта, — в очередь (§3.8 п.2). */
    private suspend fun transferGuest() {
        val local = progress.all()
        if (local.isEmpty()) return
        val remote = account.timecodes().associateBy { it.episodeId }
        enqueue(TimecodeMerge.guestUploads(local, remote))
    }

    /** Последние просмотры аккаунта → «Продолжить просмотр» (раз в 2 мин, если не [force]). */
    suspend fun pullRecent(force: Boolean = true) {
        if (!isUser) return
        val now = System.currentTimeMillis()
        if (!force && now - lastPullMs < PULL_INTERVAL_MS) return
        lastPullMs = now
        val items = account.history(page = 1, limit = 40).data.filter { it.episode?.release != null }
        if (items.isEmpty()) return
        val local = progress.getAll(items.map { it.episodeId })
        val waiting = pending.ids().toSet()
        // для досмотренных последних эпизодов нужен следующий: релизы с эпизодами — одним запросом
        val latest = items.groupBy { h -> h.episode!!.release!!.id }
            .mapValues { (_, l) -> l.maxBy { parseMs(it.updatedAt) ?: 0L } }
        val needNext = latest.filterValues { h ->
            h.isWatched || PlaybackRules.isWatched(h.time.toInt(), h.episode?.duration ?: 0)
        }.keys
        val episodes = runCatching { content.releasesByIds(needNext, withEpisodes = true) }.getOrDefault(emptyList())
            .associate { it.id to PlaybackRules.ordered(it.episodes) }
        for (h in items) {
            val ep = h.episode ?: continue
            val rel = ep.release ?: continue
            val remote = RemoteTimecode(h.episodeId, h.time.toInt(), h.isWatched, parseMs(h.updatedAt))
            val old = local[h.episodeId]
            if (!TimecodeMerge.remoteWins(old, remote, h.episodeId in waiting)) continue
            val list = episodes[rel.id].orEmpty()
            val next = list.getOrNull(list.indexOfFirst { it.id == ep.id } + 1).takeIf { list.any { it.id == ep.id } }
            val dur = ep.duration ?: old?.durationSec ?: 0
            progress.saveFromAccount(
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
                    watched = h.isWatched,
                    updatedAtMs = remote.updatedAtMs ?: now,
                    nextEpisodeId = next?.id ?: old?.nextEpisodeId,
                    nextEpisodeNumber = next?.number ?: old?.nextEpisodeNumber,
                ),
            )
        }
    }

    /** Прогресс эпизодов релиза из аккаунта (страница релиза, «Все эпизоды»): один запрос. */
    suspend fun pullRelease(release: ReleaseDto) {
        if (!isUser || release.episodes.isEmpty()) return
        val views = account.releaseTimecodes(release.id)
        if (views.isEmpty()) return
        val eps = PlaybackRules.ordered(release.episodes)
        val local = progress.getAll(views.map { it.episodeId })
        val waiting = pending.ids().toSet()
        val now = System.currentTimeMillis()
        for (v in views) {
            val i = eps.indexOfFirst { it.id == v.episodeId }
            if (i < 0) continue
            val ep = eps[i]
            val remote = RemoteTimecode(v.episodeId, v.time.toInt(), v.isWatched, parseMs(v.updatedAt))
            if (!TimecodeMerge.remoteWins(local[v.episodeId], remote, v.episodeId in waiting)) continue
            val dur = ep.duration ?: 0
            val next = eps.getOrNull(i + 1)
            progress.saveFromAccount(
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
                    watched = v.isWatched,
                    updatedAtMs = remote.updatedAtMs ?: now,
                    nextEpisodeId = next?.id,
                    nextEpisodeNumber = next?.number,
                ),
            )
        }
    }

    companion object {
        const val FLUSH_DELAY_MS = 30_000L
        const val BATCH_PAUSE_MS = 60_000L
        const val PULL_INTERVAL_MS = 120_000L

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
        sync.flush()
        return Result.success()
    }

    companion object {
        private const val NAME = "timecodes-sync"

        fun schedule(context: Context) {
            val req = OneTimeWorkRequestBuilder<SyncWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setInitialDelay(30, TimeUnit.SECONDS)
                .build()
            runCatching { WorkManager.getInstance(context).enqueueUniqueWork(NAME, ExistingWorkPolicy.KEEP, req) }
        }
    }
}
