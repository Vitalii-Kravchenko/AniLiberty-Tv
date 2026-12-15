package com.anilibertytv.box.core.util

import java.util.Locale

/** Форматирование для интерфейса на русском. */
object Format {
    private val ru = Locale.forLanguageTag("ru")

    /** 19293184 → «18,4 МБ». */
    fun megabytes(bytes: Long): String = String.format(ru, "%.1f МБ", bytes / 1048576.0)

    /** Русское множественное число: plural(5, "минута", "минуты", "минут"). */
    fun plural(n: Long, one: String, few: String, many: String): String {
        val m10 = n % 10
        val m100 = n % 100
        return when {
            m10 == 1L && m100 != 11L -> one
            m10 in 2..4 && m100 !in 12..14 -> few
            else -> many
        }
    }

    /** «только что», «5 минут назад», «3 часа назад», «2 дня назад». */
    fun ago(thenMs: Long, nowMs: Long = System.currentTimeMillis()): String {
        val min = (nowMs - thenMs).coerceAtLeast(0) / 60000
        return when {
            min < 1 -> "только что"
            min < 60 -> "$min ${plural(min, "минуту", "минуты", "минут")} назад"
            min < 60 * 24 -> (min / 60).let { "$it ${plural(it, "час", "часа", "часов")} назад" }
            else -> (min / 1440).let { "$it ${plural(it, "день", "дня", "дней")} назад" }
        }
    }
}
