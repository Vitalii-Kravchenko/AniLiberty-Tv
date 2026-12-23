package com.anilibertytv.box.core.database

import android.database.SQLException
import android.util.Log
import com.anilibertytv.box.core.util.BoxClock
import com.anilibertytv.shared.progress.ContinueItem
import com.anilibertytv.shared.progress.ContinueWatching
import com.anilibertytv.shared.progress.LocalTimecode
import com.anilibertytv.shared.model.EpisodeDto
import com.anilibertytv.shared.model.ReleaseDto
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.launch

/** Что поменялось в прогрессе по действию зрителя — синхронизация повторяет это в аккаунте. */
sealed interface ProgressChange {
    data class Saved(val items: List<LocalTimecode>) : ProgressChange
    data class Deleted(val episodeIds: List<String>) : ProgressChange

    /** «Сбросить прогресс» релиза: в аккаунте могут быть эпизоды, которых нет на устройстве. */
    data class ReleaseReset(val releaseId: Int, val episodeIds: List<String>) : ProgressChange
}

/**
 * Прогресс просмотра на устройстве: ряд «Продолжить просмотр», прогресс эпизодов, сохранение из плеера.
 * Это источник правды для экранов и у гостя, и у вошедшего зрителя: аккаунт синхронизируется
 * с этой таблицей в фоне (§5.3), поэтому интерфейс никогда не ждёт сеть.
 */
class ProgressRepository(private val dao: TimecodeDao, private val clock: BoxClock = BoxClock.Trusted) {

    val continueWatching: Flow<List<ContinueItem>> =
        dao.observeLatest().orEmpty().map { list -> ContinueWatching.build(list.map { it.toModel() }) }

    private val _changes = MutableSharedFlow<ProgressChange>(extraBufferCapacity = 64)
    /** Изменения от зрителя (не от синхронизации): плеер, меню эпизода, «Отметить все». */
    val changes: SharedFlow<ProgressChange> = _changes.asSharedFlow()

    /** Серия идёт прямо сейчас: плеер пишет место каждые 5 с, а системе телевизора так часто оно не нужно. */
    val watching = MutableStateFlow(false)

    /** releaseId → что видели; одна выборка GROUP BY на все постеры «Моё» и главной. */
    val seen: Flow<Map<Int, ReleaseSeen>> = dao.observeSeen().orEmpty().map { list -> list.associateBy { it.releaseId } }

    /** releaseId → последнее, что смотрели на этой приставке. */
    val latest: Flow<Map<Int, LocalTimecode>> = dao.observeLatest().orEmpty()
        .map { list -> list.associate { it.releaseId to it.toModel() } }
        .flowOn(Dispatchers.Default)

    /** Таймкоды одного релиза: episodeId → таймкод. */
    fun release(releaseId: Int): Flow<Map<String, LocalTimecode>> =
        dao.observeRelease(releaseId).orEmpty().map { list -> list.associate { it.episodeId to it.toModel() } }

    /** Аниме, где досмотрели последнюю вышедшую серию; смотревшиеся до [sinceMs] не считаем. */
    suspend fun waitingNext(sinceMs: Long): List<Int> =
        latest.first().values.filter { it.updatedAtMs >= sinceMs && ContinueWatching.waitsNext(it) }
            .sortedByDescending { it.updatedAtMs }.take(WAITING_NEXT).map { it.releaseId }

    /** Вышла следующая серия: аниме возвращается в «Продолжить просмотр» и на главный экран ТВ. */
    suspend fun learnNext(releases: List<ReleaseDto>) {
        val seen = latest.first()
        for (r in releases) {
            val t = seen[r.id] ?: continue
            val fresh = ContinueWatching.withNext(t, r.episodes)
            if (fresh !== t) write { dao.setNext(t.episodeId, fresh.nextEpisodeId!!, fresh.nextEpisodeNumber.orEmpty()) }
        }
    }

    /** База не открылась — серия просто начнётся без сохранённого места. */
    suspend fun get(episodeId: String): LocalTimecode? = try {
        dao.get(episodeId)?.toModel()
    } catch (e: SQLException) {
        Log.w("Progress", "не читается: ${e.message}")
        null
    }

    suspend fun getAll(ids: List<String>): Map<String, LocalTimecode> =
        if (ids.isEmpty()) emptyMap() else ids.chunked(500).flatMap { dao.getAll(it) }.associate { it.episodeId to it.toModel() }

    suspend fun all(): List<LocalTimecode> = dao.all().map { it.toModel() }

    suspend fun save(t: LocalTimecode) {
        var saved = t
        write { saved = t.copy(updatedAtMs = stamp(t.updatedAtMs)); dao.upsert(TimecodeEntity.from(saved)) } || return
        _changes.emit(ProgressChange.Saved(listOf(saved)))
    }

    /** Несколько записей разом («Отметить все просмотренными»): в аккаунт уходят одним пакетом. */
    suspend fun saveAll(items: List<LocalTimecode>) {
        var saved = items
        write {
            // по одной: порядок серий сохраняется и при отставших часах
            var last: Long? = null
            saved = items.map { t -> t.copy(updatedAtMs = clock.stamp(t.updatedAtMs) { last ?: dao.lastAt() ?: 0L }).also { last = it.updatedAtMs } }
            saved.forEach { dao.upsert(TimecodeEntity.from(it)) }
        } || return
        _changes.emit(ProgressChange.Saved(saved))
    }

    /** Часы приставки отстали — запись всё равно самая свежая. */
    private suspend fun stamp(at: Long): Long = clock.stamp(at) { dao.lastAt() ?: 0L }

    /** Запись, пришедшая из аккаунта: обратно в аккаунт не отправляется. */
    suspend fun saveFromAccount(t: LocalTimecode) {
        write { dao.upsert(TimecodeEntity.from(t)) }
    }

    /** Сохранение из плеера: не отменяется вместе с экраном (выход из плеера, onCleared). */
    fun saveInBackground(t: LocalTimecode) {
        scope.launch { runCatching { save(t) } }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Запись, которой не страшен заполненный диск: false — не вышло, прогресс остался прежним.
     * Раньше ошибка базы закрывала приложение: ловить её было некому.
     */
    private suspend fun write(block: suspend () -> Unit): Boolean = try {
        block()
        true
    } catch (e: SQLException) {
        Log.w("Progress", "не сохранилось: ${e.message}")
        false
    }

    /**
     * База не открылась (на диске нет места даже для её служебных файлов): экран работает без прогресса,
     * а место появилось — прогресс возвращается сам.
     */
    private fun <T> Flow<List<T>>.orEmpty(): Flow<List<T>> = retryWhen { e, _ ->
        if (e !is SQLException) return@retryWhen false
        Log.w("Progress", "не читается: ${e.message}")
        emit(emptyList())
        delay(READ_AGAIN_MS)
        true
    }

    suspend fun delete(episodeId: String) {
        write { dao.delete(episodeId) } || return
        _changes.emit(ProgressChange.Deleted(listOf(episodeId)))
    }

    /** «Просмотрено» / «Не просмотрено» из меню эпизода (§4.4): уходит в аккаунт как обычный таймкод. */
    suspend fun setWatched(r: ReleaseDto, ep: EpisodeDto, watched: Boolean) {
        val i = r.episodes.indexOfFirst { it.id == ep.id }
        val dur = ep.duration ?: 0
        save(timecodeOf(r, ep, r.episodes.getOrNull(i + 1), if (watched) dur else 0, dur, watched, System.currentTimeMillis()))
    }

    suspend fun resetRelease(releaseId: Int) {
        var ids = emptyList<String>()
        write { ids = dao.episodeIds(releaseId); dao.deleteRelease(releaseId) } || return
        _changes.emit(ProgressChange.ReleaseReset(releaseId, ids))
    }
}

private const val READ_AGAIN_MS = 30_000L
private const val WAITING_NEXT = 50

/** Таймкод эпизода [ep] релиза [r] со снимком названия и картинок для «Продолжить просмотр». */
fun timecodeOf(r: ReleaseDto, ep: EpisodeDto, next: EpisodeDto?, positionSec: Int, durationSec: Int, watched: Boolean, atMs: Long) = LocalTimecode(
    episodeId = ep.id,
    releaseId = r.id,
    releaseAlias = r.alias,
    releaseName = r.name.main,
    poster = r.poster?.best(),
    episodeNumber = ep.number,
    episodeName = ep.name,
    preview = ep.preview?.best(),
    positionSec = positionSec,
    durationSec = durationSec,
    watched = watched,
    updatedAtMs = atMs,
    nextEpisodeId = next?.id,
    nextEpisodeNumber = next?.number,
)
