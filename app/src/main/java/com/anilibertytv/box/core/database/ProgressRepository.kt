package com.anilibertytv.box.core.database

import android.database.SQLException
import android.util.Log
import androidx.annotation.VisibleForTesting
import com.anilibertytv.box.core.util.BoxClock
import com.anilibertytv.shared.progress.ContinueItem
import com.anilibertytv.shared.progress.ContinueWatching
import com.anilibertytv.shared.progress.LocalTimecode
import com.anilibertytv.shared.model.EpisodeDto
import com.anilibertytv.shared.model.ReleaseDto
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Что поменялось в прогрессе по действию зрителя [owner] — синхронизация повторяет это в его аккаунте. */
sealed interface ProgressChange {
    val owner: Int

    data class Saved(override val owner: Int, val items: List<LocalTimecode>) : ProgressChange
    data class Deleted(override val owner: Int, val episodeIds: List<String>) : ProgressChange

    /** «Сбросить прогресс» релиза: в аккаунте могут быть эпизоды, которых нет на устройстве. */
    data class ReleaseReset(override val owner: Int, val releaseId: Int, val episodeIds: List<String>) : ProgressChange
}

/**
 * Прогресс просмотра на устройстве: ряд «Продолжить просмотр», прогресс эпизодов, сохранение из плеера.
 * Это источник правды для экранов и у гостя, и у вошедшего зрителя: аккаунт синхронизируется
 * с этой таблицей в фоне (§5.3), поэтому интерфейс никогда не ждёт сеть.
 *
 * История у каждого своя: гость и каждый аккаунт видят и пишут только свои записи. Кто сейчас у
 * телевизора, говорит [viewers] (null — ещё не знаем: экраны и запись ждут).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ProgressRepository(
    private val dao: TimecodeDao,
    private val clock: BoxClock = BoxClock.Trusted,
    viewers: Flow<Int?>? = null,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _viewer = MutableStateFlow(if (viewers == null) Viewer.GUEST else null)

    /** Запись и смена владельца записей — по очереди: иначе место, записанное в этот миг, осталось бы ничьим. */
    private val owning = Mutex()

    init {
        if (viewers != null) scope.launch {
            viewers.collect { v ->
                if (v != null) owning.withLock {
                    write {
                        // общая история до 0.8.30 — тому, кто сейчас вошёл: в его аккаунт она уже отправлена
                        if (v != Viewer.UNNAMED) dao.move(Viewer.BEFORE, v)
                        if (v == Viewer.GUEST) {
                            dao.forgetPending(v)
                            dao.forget(Viewer.UNNAMED)
                        } else if (v > 0) dao.move(Viewer.UNNAMED, v)
                    }
                    _viewer.value = v
                } else {
                    _viewer.value = null
                }
            }
        }
    }

    /** Останавливает фоновые записи и ждёт начатую. Нужно тестам: базу закрывают только они. */
    @VisibleForTesting
    suspend fun stop() = scope.coroutineContext.job.cancelAndJoin()

    /** Чья история сейчас; null — ещё не знаем. */
    val current: StateFlow<Int?> get() = _viewer

    /** Запись в очередь опоздала: номер аккаунта [Viewer.UNNAMED] уже известен — она его. */
    suspend fun settle(owner: Int) {
        if (owner != Viewer.UNNAMED) return
        owning.withLock { _viewer.value?.takeIf { it > 0 }?.let { v -> write { dao.move(owner, v) } } }
    }

    /** Чья история сейчас. Плеер спрашивает один раз: сессию закрыли посреди серии — место остаётся в аккаунте. */
    suspend fun viewer(): Int = _viewer.filterNotNull().first()

    private fun <T> mine(block: (Int) -> Flow<List<T>>): Flow<List<T>> = _viewer.filterNotNull().flatMapLatest { block(it).orEmpty() }

    val continueWatching: Flow<List<ContinueItem>> =
        mine(dao::observeLatest).map { list -> ContinueWatching.build(list.map { it.toModel() }) }

    private val _changes = MutableSharedFlow<ProgressChange>(extraBufferCapacity = 64)
    /** Изменения от зрителя (не от синхронизации): плеер, меню эпизода, «Отметить все». */
    val changes: SharedFlow<ProgressChange> = _changes.asSharedFlow()

    /** Серия идёт прямо сейчас: плеер пишет место каждые 5 с, а системе телевизора так часто оно не нужно. */
    val watching = MutableStateFlow(false)

    /** releaseId → что видели; одна выборка GROUP BY на все постеры «Моё» и главной. */
    val seen: Flow<Map<Int, ReleaseSeen>> = mine(dao::observeSeen).map { list -> list.associateBy { it.releaseId } }

    /** releaseId → последнее, что смотрели на этой приставке. */
    val latest: Flow<Map<Int, LocalTimecode>> = mine(dao::observeLatest)
        .map { list -> list.associate { it.releaseId to it.toModel() } }
        .flowOn(Dispatchers.Default)

    /** Таймкоды одного релиза: episodeId → таймкод. */
    fun release(releaseId: Int): Flow<Map<String, LocalTimecode>> =
        mine { dao.observeRelease(it, releaseId) }.map { list -> list.associate { it.episodeId to it.toModel() } }

    /** Аниме, где досмотрели последнюю вышедшую серию; смотревшиеся до [sinceMs] не считаем. */
    suspend fun waitingNext(sinceMs: Long): List<Int> =
        latest.first().values.filter { it.updatedAtMs >= sinceMs && ContinueWatching.waitsNext(it) }
            .sortedByDescending { it.updatedAtMs }.take(WAITING_NEXT).map { it.releaseId }

    /** Вышла следующая серия: аниме возвращается в «Продолжить просмотр» и на главный экран ТВ. */
    suspend fun learnNext(releases: List<ReleaseDto>) {
        val owner = viewer()
        val seen = latest.first()
        for (r in releases) {
            val t = seen[r.id] ?: continue
            val fresh = ContinueWatching.withNext(t, r.episodes)
            if (fresh !== t) write { dao.setNext(owner, t.episodeId, fresh.nextEpisodeId!!, fresh.nextEpisodeNumber.orEmpty()) }
        }
    }

    /** База не открылась — серия просто начнётся без сохранённого места. */
    suspend fun get(episodeId: String): LocalTimecode? = try {
        dao.get(viewer(), episodeId)?.toModel()
    } catch (e: SQLException) {
        Log.w("Progress", "не читается: ${e.message}")
        null
    }

    suspend fun getAll(ids: List<String>, owner: Int): Map<String, LocalTimecode> =
        if (ids.isEmpty()) emptyMap() else ids.chunked(500).flatMap { dao.getAll(owner, it) }.associate { it.episodeId to it.toModel() }

    suspend fun all(): List<LocalTimecode> = dao.all(viewer()).map { it.toModel() }

    suspend fun save(t: LocalTimecode, owner: Int? = null) {
        var saved = t
        val of = own(owner) {
            val old = if (t.watched || t.positionSec <= 0) null else dao.get(it, t.episodeId)
            saved = t.copy(updatedAtMs = stamp(t.updatedAtMs), again = old != null && (old.watched || old.again))
            dao.upsert(TimecodeEntity.from(saved, it))
        } ?: return
        _changes.emit(ProgressChange.Saved(of, listOf(saved)))
    }

    /** Несколько записей разом («Отметить все просмотренными»): в аккаунт уходят одним пакетом. */
    suspend fun saveAll(items: List<LocalTimecode>) {
        var saved = items
        val of = own {
            // по одной: порядок серий сохраняется и при отставших часах
            var last: Long? = null
            saved = items.map { t -> t.copy(updatedAtMs = clock.stamp(t.updatedAtMs) { last ?: dao.lastAt() ?: 0L }).also { last = it.updatedAtMs } }
            saved.forEach { t -> dao.upsert(TimecodeEntity.from(t, it)) }
        } ?: return
        _changes.emit(ProgressChange.Saved(of, saved))
    }

    /** Часы приставки отстали — запись всё равно самая свежая. */
    private suspend fun stamp(at: Long): Long = clock.stamp(at) { dao.lastAt() ?: 0L }

    /** Запись, пришедшая из аккаунта [owner]: обратно в аккаунт не отправляется. */
    suspend fun saveFromAccount(t: LocalTimecode, owner: Int) {
        write { dao.upsert(TimecodeEntity.from(t, owner)) }
    }

    /** Сохранение из плеера: не отменяется вместе с экраном (выход из плеера, onCleared). [owner] — кто начал смотреть. */
    fun saveInBackground(t: LocalTimecode, owner: Int?) {
        scope.launch { runCatching { save(t, owner) } }
    }

    /** Запись в историю [owner] (null — того, кто сейчас у телевизора). Возвращает, в чью, или null — не вышло. */
    private suspend fun own(owner: Int? = null, block: suspend (Int) -> Unit): Int? {
        val now = viewer()
        return owning.withLock {
            // серию начали, когда номер аккаунта ещё не пришёл, а теперь он известен
            val of = if (owner == null || owner == Viewer.UNNAMED) _viewer.value ?: now else owner
            // закончилась и сессия: чья это была история, уже не узнать, а гостю она чужая
            if (owner == Viewer.UNNAMED && of == Viewer.GUEST) null else of.takeIf { write { block(of) } }
        }
    }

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
        val of = own { dao.delete(it, episodeId) } ?: return
        _changes.emit(ProgressChange.Deleted(of, listOf(episodeId)))
    }

    /** «Просмотрено» / «Не просмотрено» из меню эпизода (§4.4): уходит в аккаунт как обычный таймкод. */
    suspend fun setWatched(r: ReleaseDto, ep: EpisodeDto, watched: Boolean) {
        val i = r.episodes.indexOfFirst { it.id == ep.id }
        val dur = ep.duration ?: 0
        save(timecodeOf(r, ep, r.episodes.getOrNull(i + 1), if (watched) dur else 0, dur, watched, System.currentTimeMillis()))
    }

    suspend fun resetRelease(releaseId: Int) {
        var ids = emptyList<String>()
        val of = own { ids = dao.episodeIds(it, releaseId); dao.deleteRelease(it, releaseId) } ?: return
        _changes.emit(ProgressChange.ReleaseReset(of, releaseId, ids))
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
