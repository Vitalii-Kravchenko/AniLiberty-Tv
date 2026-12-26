package com.anilibertytv.box.core.data

import com.anilibertytv.shared.schedule.airDay
import com.anilibertytv.box.core.util.Freshness
import com.anilibertytv.shared.api.AniLibertyApi
import com.anilibertytv.shared.model.ReleaseDto
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import javax.inject.Inject
import javax.inject.Singleton

/** Жанры и начало описания релиза; [day] — день выхода серий (1 — Пн), пока они выходят; [at] — когда узнали. */
@Serializable
data class ReleaseText(val genres: List<String> = emptyList(), val description: String? = null, val at: Long = 0, val day: Int? = null)

private val Spaces = Regex("\\s+")

/** Описание в одну строку: переносы и двойные пробелы с сайта в двух строках hero не нужны. */
fun ReleaseDto.oneLineDescription(): String? = description?.replace(Spaces, " ")?.trim()

/**
 * Жанры и описание для «Продолжить просмотр»: место просмотра хранится без них. Узнаём одним запросом на
 * весь ряд, раз в неделю (пока серии выходят — раз в сутки), и держим на диске — без сети они тоже видны.
 */
@Singleton
class ReleaseTexts @Inject constructor(private val api: AniLibertyApi, private val disk: DiskCache) {
    private val _texts = MutableStateFlow<Map<Int, ReleaseText>>(emptyMap())
    val texts: StateFlow<Map<Int, ReleaseText>> = _texts.asStateFlow()

    private val lock = Mutex()
    private var loaded = false

    /** Узнать недостающие. Сеть не ответила — остаётся, что знали; спросим при следующем показе главной. */
    suspend fun learn(ids: List<Int>) = lock.withLock {
        if (!loaded) {
            _texts.value = runCatching { disk.read(KEY, Serializer)?.value }.getOrNull().orEmpty()
            loaded = true
        }
        val now = Freshness.clock()
        val need = ids.filter { id -> _texts.value[id]?.let { now - it.at in 0 until (if (it.day != null) DAY_MS else CoverRules.TTL_MS) } != true }
        if (need.isEmpty()) return@withLock
        try {
            val got = api.releaseTexts(need).associate { r ->
                r.id to ReleaseText(r.genres.map { it.name }.filter { it.isNotBlank() }, r.oneLineDescription()?.take(LENGTH)?.ifBlank { null }, now, r.airDay)
            }
            // релиза в ответе нет (сняли с сайта) — тоже запоминаем, а прежний текст оставляем
            val all = _texts.value + need.associateWith { got[it] ?: _texts.value[it]?.copy(at = now) ?: ReleaseText(at = now) }
            _texts.value = if (all.size <= KEEP) all else all.entries.sortedByDescending { it.key in ids }.take(KEEP).associate { it.toPair() }
            runCatching { disk.write(KEY, Serializer, _texts.value) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }

    private companion object {
        const val KEY = "texts:index2"
        /** Серии ещё выходят: сезон мог закончиться, день — смениться. */
        const val DAY_MS = 24 * 3_600_000L
        /** На экране — две строки, около 150 знаков. */
        const val LENGTH = 300
        const val KEEP = 100
        val Serializer = MapSerializer(Int.serializer(), ReleaseText.serializer())
    }
}
