package com.anilibertytv.shared.prefetch

import com.anilibertytv.shared.storage.StorageMath

/** Место под серии, которые скачивают вручную (§5.6). Чистые функции, покрыты тестами. */
object DownloadSpace {
    /** Обычная серия — 24 минуты: на неё и рассчитаны размеры в [PrefetchSpace]. */
    private const val USUAL_SEC = 24 * 60

    /**
     * Сколько займёт серия: [perEpisode] — обычная на этом устройстве, длинная (фильм) или короткая —
     * по длительности. [onDisk] — что уже скачано «Сериями заранее»: второй раз это место не нужно.
     */
    fun need(perEpisode: Long, durationSec: Int?, onDisk: Long = 0): Long {
        val sec = durationSec?.takeIf { it > 0 } ?: USUAL_SEC
        return (perEpisode * sec / USUAL_SEC - onDisk).coerceAtLeast(0)
    }

    /** По скачанным сериям того же аниме ([known]: байты и длительность); не по чему — null. */
    fun like(known: List<Pair<Long, Int>>, durationSec: Int?): Long? {
        val timed = known.filter { it.first > 0 && it.second > 0 }
        if (timed.isEmpty()) return null
        val perSec = timed.sumOf { it.first }.toDouble() / timed.sumOf { it.second }
        return (perSec * (durationSec?.takeIf { it > 0 } ?: (timed.sumOf { it.second } / timed.size))).toLong()
    }

    /**
     * Сколько можно занять, не трогая запас системы. [prefetched] — «Серии заранее»: они уступают место
     * тому, что человек попросил сам. [queued] — обещано сериям, которые уже в очереди.
     */
    fun free(total: Long, free: Long, prefetched: Long, queued: Long): Long =
        (free + prefetched - StorageMath.reserve(total) - queued).coerceAtLeast(0)

    sealed interface Answer {
        data object Fits : Answer
        /** Затронут запас системы: не качаем. */
        data class NoSpace(val need: Long, val free: Long) : Answer
        /** Запас цел, но «Место под серии» из настроек кончилось: спрашиваем. */
        data class OverLimit(val need: Long, val limit: Long, val used: Long) : Answer
    }

    /** [used] — скачано вручную и в очереди. [limit] = 0 — «Серии заранее» на этой приставке не работают, спрашивать не о чем. */
    fun check(need: Long, free: Long, limit: Long, used: Long, limitAgreed: Boolean = false): Answer = when {
        need > free -> Answer.NoSpace(need, free)
        !limitAgreed && limit > 0 && used + need > limit -> Answer.OverLimit(need, limit, used)
        else -> Answer.Fits
    }

    /** Ждать после сбоя сети: 5, 10, 20, 40 с и дальше раз в минуту. */
    fun retryDelayMs(failures: Int): Long = (5_000L shl (failures - 1).coerceIn(0, 4)).coerceAtMost(60_000L)
}
