package com.anilibertytv.box.core.database

import com.anilibertytv.shared.progress.ContinueItem
import com.anilibertytv.shared.progress.ContinueWatching
import com.anilibertytv.shared.progress.LocalTimecode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.map

/** Прогресс просмотра на устройстве: ряд «Продолжить просмотр», прогресс эпизодов, сохранение из плеера. */
class ProgressRepository(private val dao: TimecodeDao) {

    val continueWatching: Flow<List<ContinueItem>> =
        dao.observeAll().map { list -> ContinueWatching.build(list.map { it.toModel() }) }

    /** Таймкоды одного релиза: episodeId → таймкод. */
    fun release(releaseId: Int): Flow<Map<String, LocalTimecode>> =
        dao.observeRelease(releaseId).map { list -> list.associate { it.episodeId to it.toModel() } }

    suspend fun get(episodeId: String): LocalTimecode? = dao.get(episodeId)?.toModel()

    suspend fun save(t: LocalTimecode) = dao.upsert(TimecodeEntity.from(t))

    /** Сохранение из плеера: не отменяется вместе с экраном (выход из плеера, onCleared). */
    fun saveInBackground(t: LocalTimecode) {
        scope.launch { runCatching { save(t) } }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    suspend fun delete(episodeId: String) = dao.delete(episodeId)

    suspend fun resetRelease(releaseId: Int) = dao.deleteRelease(releaseId)
}
