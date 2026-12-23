package com.anilibertytv.box.core.util

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Не устарело ли то, что на экране. Приложение живёт в памяти и после выключения телевизора: включили
 * назавтра — а на главной и в расписании всё ещё вчерашнее, потому что загружались они один раз, при
 * запуске. Экран снова виден и показанному больше [ttlMs] или наступил другой день — перечитываем тихо.
 */
class Freshness(private val ttlMs: Long) {
    @Volatile private var at = 0L

    /** Показали загруженное в момент [atMs]: только что из сети или из кеша на диске. */
    fun loaded(atMs: Long = clock()) { at = atMs }

    /** Полученное больше не годится. */
    fun reset() { at = 0L }

    /** Ещё ничего не показали — не устарело: первая загрузка идёт сама. */
    fun stale(): Boolean {
        if (at == 0L) return false
        val now = clock()
        return now - at !in 0 until ttlMs || anotherDay()
    }

    /** Загрузили и ещё не устарело. */
    fun fresh(): Boolean = at != 0L && !stale()

    /** Показанное загрузили не сегодня. */
    fun anotherDay(): Boolean = at != 0L && day(clock()) != day(at)

    companion object {
        const val SHOWN_TTL_MS = 30L * 60 * 1000

        /** Часы; в тестах — свои. */
        internal var clock: () -> Long = System::currentTimeMillis

        private fun day(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate()

        /** Сегодня по этим же часам. */
        fun today(): LocalDate = day(clock())
    }
}
