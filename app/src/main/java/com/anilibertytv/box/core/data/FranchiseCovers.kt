package com.anilibertytv.box.core.data

import com.anilibertytv.shared.api.AniLibertyApi
import com.anilibertytv.shared.model.FranchiseDto
import com.anilibertytv.shared.model.ImageSetDto
import com.anilibertytv.shared.model.ReleaseDto
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import javax.inject.Inject
import javax.inject.Singleton

/** Картинка для франшизы без своей ([path] = null — не нашлось и у частей) и когда узнали. */
@Serializable
data class FranchiseCover(val path: String? = null, val at: Long = 0)

/** Откуда взять картинку франшизы, если на сайте её нет, — без Android и сети, для тестов. */
object FranchiseCoverRules {
    fun missing(f: FranchiseDto): Boolean = f.image?.best().isNullOrBlank()

    /** Части от новых к старым: широкие кадры на сайте есть только у новых релизов. */
    fun newestFirst(f: FranchiseDto): List<Int> =
        f.releases.sortedByDescending { it.sortOrder }.mapNotNull { r -> (r.release?.id ?: r.releaseId).takeIf { it > 0 } }

    /** Широкий кадр релиза (1920×1080) — лучший вариант: дальше части не спрашиваем. */
    fun wide(r: ReleaseDto): String? = r.backgroundCovers.firstNotNullOfOrNull { c -> c.preview?.ifBlank { null } }

    /**
     * Широкого кадра нет ни у одной части ([parts] — от новых к старым): кадр первой серии (он тоже
     * 16:9; первая серия первой части — без спойлеров), иначе постер первой части.
     */
    fun fallback(parts: List<ReleaseDto>): String? {
        val old = parts.asReversed()
        return old.firstNotNullOfOrNull { r -> r.episodes.sortedBy { it.sortOrder }.firstNotNullOfOrNull { it.preview?.best()?.ifBlank { null } } }
            ?: old.firstNotNullOfOrNull { it.poster?.best()?.ifBlank { null } }
    }

    fun with(f: FranchiseDto, cover: FranchiseCover?): FranchiseDto =
        if (cover?.path == null || !missing(f)) f else f.copy(image = ImageSetDto(preview = cover.path))
}

/**
 * Картинки франшиз, для которых сайт свою не загрузил (в декабре 2026-го — 14 из 280, среди них
 * «Фрирен»): раньше вместо них была пустая серая плашка. Берём кадр одной из частей; ответ хранится
 * на диске неделю, поэтому сеть нужна один раз. Появится своя картинка — покажем её.
 */
@Singleton
class FranchiseCovers @Inject constructor(private val api: AniLibertyApi, private val disk: DiskCache) {
    private val lock = Mutex()
    private var known: Map<String, FranchiseCover>? = null

    /**
     * Список с картинками: сразу — с теми, что уже знаем, потом — по мере того как находятся
     * остальные. Без сети список остаётся как есть.
     */
    fun complete(list: List<FranchiseDto>): Flow<List<FranchiseDto>> = flow {
        val lacking = list.filter(FranchiseCoverRules::missing)
        if (lacking.isEmpty()) {
            emit(list)
            return@flow
        }
        val now = System.currentTimeMillis()
        fun filled(covers: Map<String, FranchiseCover>) = list.map { FranchiseCoverRules.with(it, covers[it.id]) }
        var covers = load()
        emit(filled(covers))
        for (f in lacking) {
            if (fresh(covers[f.id], now)) continue
            val found = find(f) ?: continue
            covers = save(f.id, found)
            emit(filled(covers))
        }
    }

    /** Спросить части; null — сеть не ответила, попробуем в другой раз. */
    private suspend fun find(f: FranchiseDto): FranchiseCover? = try {
        val full = if (f.releases.isEmpty()) api.franchise(f.id) else f
        val seen = mutableListOf<ReleaseDto>()
        var path: String? = null
        for (id in FranchiseCoverRules.newestFirst(full)) {
            val r = api.releaseImages(id)
            path = FranchiseCoverRules.wide(r)
            if (path != null) break
            seen += r
        }
        FranchiseCover(path ?: FranchiseCoverRules.fallback(seen), System.currentTimeMillis())
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private fun fresh(c: FranchiseCover?, now: Long) = c != null && now - c.at in 0 until CoverRules.TTL_MS

    private suspend fun load(): Map<String, FranchiseCover> = lock.withLock { loadLocked() }

    private suspend fun loadLocked(): Map<String, FranchiseCover> =
        known ?: runCatching { disk.read(KEY, Serializer)?.value }.getOrNull().orEmpty().also { known = it }

    private suspend fun save(id: String, c: FranchiseCover): Map<String, FranchiseCover> = lock.withLock {
        val next = loadLocked() + (id to c)
        known = next
        runCatching { disk.write(KEY, Serializer, next) }
        next
    }

    private companion object {
        const val KEY = "covers:franchises"
        val Serializer = MapSerializer(String.serializer(), FranchiseCover.serializer())
    }
}
