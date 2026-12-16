package com.anilibertytv.box.core.database

import com.anilibertytv.shared.progress.ContinueItem
import com.anilibertytv.shared.progress.ContinueWatching
import com.anilibertytv.shared.progress.LocalTimecode
import com.anilibertytv.shared.model.EpisodeDto
import com.anilibertytv.shared.model.ReleaseDto
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.map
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
class ProgressRepository(private val dao: TimecodeDao) {

    val continueWatching: Flow<List<ContinueItem>> =
        dao.observeAll().map { list -> ContinueWatching.build(list.map { it.toModel() }) }

    private val _changes = MutableSharedFlow<ProgressChange>(extraBufferCapacity = 64)
    /** Изменения от зрителя (не от синхронизации): плеер, меню эпизода, «Отметить все». */
    val changes: SharedFlow<ProgressChange> = _changes.asSharedFlow()

    /** releaseId → что видели; одна выборка GROUP BY на все постеры «Моё» и главной. */
    val seen: Flow<Map<Int, ReleaseSeen>> = dao.observeSeen().map { list -> list.associateBy { it.releaseId } }

    /** Таймкоды одного релиза: episodeId → таймкод. */
    fun release(releaseId: Int): Flow<Map<String, LocalTimecode>> =
        dao.observeRelease(releaseId).map { list -> list.associate { it.episodeId to it.toModel() } }

    suspend fun get(episodeId: String): LocalTimecode? = dao.get(episodeId)?.toModel()

    suspend fun getAll(ids: List<String>): Map<String, LocalTimecode> =
        if (ids.isEmpty()) emptyMap() else ids.chunked(500).flatMap { dao.getAll(it) }.associate { it.episodeId to it.toModel() }

    suspend fun all(): List<LocalTimecode> = dao.all().map { it.toModel() }

    suspend fun save(t: LocalTimecode) {
        dao.upsert(TimecodeEntity.from(t))
        _changes.emit(ProgressChange.Saved(listOf(t)))
    }

    /** Несколько записей разом («Отметить все просмотренными»): в аккаунт уходят одним пакетом. */
    suspend fun saveAll(items: List<LocalTimecode>) {
        items.forEach { dao.upsert(TimecodeEntity.from(it)) }
        _changes.emit(ProgressChange.Saved(items))
    }

    /** Запись, пришедшая из аккаунта: обратно в аккаунт не отправляется. */
    suspend fun saveFromAccount(t: LocalTimecode) = dao.upsert(TimecodeEntity.from(t))

    /** Сохранение из плеера: не отменяется вместе с экраном (выход из плеера, onCleared). */
    fun saveInBackground(t: LocalTimecode) {
        scope.launch { runCatching { save(t) } }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    suspend fun delete(episodeId: String) {
        dao.delete(episodeId)
        _changes.emit(ProgressChange.Deleted(listOf(episodeId)))
    }

    /** «Просмотрено» / «Не просмотрено» из меню эпизода (§4.4): уходит в аккаунт как обычный таймкод. */
    suspend fun setWatched(r: ReleaseDto, ep: EpisodeDto, watched: Boolean) {
        val i = r.episodes.indexOfFirst { it.id == ep.id }
        val dur = ep.duration ?: 0
        save(timecodeOf(r, ep, r.episodes.getOrNull(i + 1), if (watched) dur else 0, dur, watched, System.currentTimeMillis()))
    }

    suspend fun resetRelease(releaseId: Int) {
        val ids = dao.episodeIds(releaseId)
        dao.deleteRelease(releaseId)
        _changes.emit(ProgressChange.ReleaseReset(releaseId, ids))
    }
}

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
