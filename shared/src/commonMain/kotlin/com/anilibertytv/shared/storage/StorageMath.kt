package com.anilibertytv.shared.storage

import kotlin.math.roundToLong

/**
 * Расчёты для «Память и кэш» (§5.5, §7.5, макет 35). Чистые функции — их же использует
 * «Серии заранее» (этап 5д), поэтому они в `shared` и покрыты тестами.
 */
object StorageMath {
    /** Гигабайт как в настройках Android и в магазине: десятичный. */
    const val GB = 1_000_000_000L
    const val MB = 1_000_000L

    /** Запас системы: 10% памяти, но не меньше 2 ГБ. Его приложение не занимает никогда. */
    fun reserve(total: Long): Long = maxOf(total / 10, 2 * GB)

    /**
     * Части полосы памяти устройства. [free] — свободно сейчас; [ours] — что занимает
     * приложение (картинки, данные, серии): эти байты уже вычтены из свободного места.
     */
    fun bar(total: Long, free: Long, ours: Long): Bar {
        val reserve = reserve(total).coerceAtMost(free.coerceAtLeast(0))
        val system = (total - free - ours).coerceAtLeast(0)
        return Bar(system = system, reserve = reserve, free = (free - reserve).coerceAtLeast(0))
    }

    data class Bar(val system: Long, val reserve: Long, val free: Long)

    /** «0,3 ГБ», «13,2 ГБ», «32 ГБ», «45 МБ», «0 МБ». */
    fun format(bytes: Long): String {
        val b = bytes.coerceAtLeast(0)
        if (b < 100 * MB) return "${(b.toDouble() / MB).roundToLong()} МБ"
        val tenths = (b.toDouble() / GB * 10).roundToLong()
        val whole = tenths / 10
        val frac = tenths % 10
        return if (frac == 0L) "$whole ГБ" else "$whole,$frac ГБ"
    }
}
