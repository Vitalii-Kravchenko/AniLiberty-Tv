package com.anilibertytv.box.core.data

import com.anilibertytv.box.core.util.Freshness
import com.anilibertytv.shared.api.AniLibertyApi
import com.anilibertytv.shared.model.ReleaseDto
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import javax.inject.Inject
import javax.inject.Singleton

/** Фоновый кадр релиза (или отметка, что его нет: [preview] = null) и когда узнали. */
@Serializable
data class CoverEntry(val preview: String? = null, val thumbnail: String? = null, val at: Long = 0)

/** Правила хранилища фонов — без Android, для тестов. */
object CoverRules {
    /** Кадр (или его отсутствие) перепроверяем раз в неделю: команда добавляет кадры к старым релизам. */
    const val TTL_MS = 7L * 24 * 60 * 60 * 1000

    /** Сколько релизов помним: ~100 байт на запись. */
    const val KEEP = 500

    fun entryOf(r: ReleaseDto, now: Long): CoverEntry {
        val c = r.backgroundCovers.firstOrNull { !it.preview.isNullOrBlank() }
        return CoverEntry(c?.preview, c?.thumbnail, now)
    }

    fun fresh(e: CoverEntry?, now: Long): Boolean = e != null && now - e.at in 0 until TTL_MS

    /** Самые свежие [KEEP] записей. */
    fun trim(map: Map<Int, CoverEntry>): Map<Int, CoverEntry> =
        if (map.size <= KEEP) map else map.entries.sortedByDescending { it.value.at }.take(KEEP).associate { it.key to it.value }
}

/**
 * Широкие фоновые кадры релизов (`background_covers`, 1920×1080). Списки API их не отдают —
 * только полный релиз. Страница релиза сообщает их сама, а главная просит кадр для карточки,
 * на которой фокус задержался: один запрос на релиз в неделю, ответ хранится на диске.
 */
@Singleton
class CoverStore @Inject constructor(private val api: AniLibertyApi, private val disk: DiskCache) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _covers = MutableStateFlow<Map<Int, CoverEntry>>(emptyMap())
    val covers: StateFlow<Map<Int, CoverEntry>> = _covers.asStateFlow()

    private val lock = Mutex()
    /** Релиз → когда спрашивали: не ответил — снова не раньше чем через [RETRY_MS]. */
    private val asked = HashMap<Int, Long>()
    private var loaded = false
    private var saveJob: Job? = null

    init {
        scope.launch { ensureLoaded() }
    }

    /** Полный релиз уже загружен (страница релиза): кадр берём из него, без запроса. */
    fun remember(r: ReleaseDto) {
        if (r.id <= 0) return
        val now = Freshness.clock()
        val e = CoverRules.entryOf(r, now)
        val old = _covers.value[r.id]
        // то же самое, но узнали давно (или кадра нет, и мы этого ещё не знали), — запоминаем, что
        // проверили: иначе полный релиз спрашивали бы заново при каждом запуске
        if (old != null && CoverRules.fresh(old, now) && old.preview == e.preview && old.thumbnail == e.thumbnail) return
        _covers.update { CoverRules.trim(it + (r.id to e)) }
        saveSoon()
    }

    /** Нужен кадр релиза [id] (фокус на карточке): спросить сервер, если не знаем или давно. */
    fun request(id: Int) {
        if (id <= 0) return
        scope.launch {
            ensureLoaded()
            val now = Freshness.clock()
            if (CoverRules.fresh(_covers.value[id], now)) return@launch
            synchronized(asked) {
                if (asked[id]?.let { now - it in 0 until RETRY_MS } == true) return@launch
                asked[id] = now
            }
            try {
                remember(api.release(id.toString()))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // без сети — фон как раньше; спросим снова позже
            }
        }
    }

    private suspend fun ensureLoaded() = lock.withLock {
        if (loaded) return@withLock
        loaded = true
        val saved = runCatching { disk.read(KEY, Serializer)?.value }.getOrNull().orEmpty()
        _covers.update { saved + it }
    }

    private fun saveSoon() {
        saveJob?.cancel()
        saveJob = scope.launch {
            delay(1_000)
            ensureLoaded()
            runCatching { disk.write(KEY, Serializer, _covers.value) }
        }
    }

    private companion object {
        const val KEY = "covers:index"
        const val RETRY_MS = 5 * 60_000L
        val Serializer = MapSerializer(Int.serializer(), CoverEntry.serializer())
    }
}
