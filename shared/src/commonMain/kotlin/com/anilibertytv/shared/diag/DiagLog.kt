package com.anilibertytv.shared.diag

import kotlinx.serialization.Serializable

/** Запись журнала ошибок (§7.5 «О приложении», §6.8). */
@Serializable
data class DiagEntry(val timeMs: Long, val level: Char, val tag: String, val message: String) {
    /** Строка для отчёта и файла: «2026-12-15 23:41:05 E net: GET aniliberty.top/api/v1/… → 503». */
    fun line(format: (Long) -> String): String = "${format(timeMs)} $level $tag: $message"

    /**
     * Показывать ли зрителю в «Журнале ошибок»: только сбои, из-за которых у него что-то не
     * загрузилось или не сыграло (уровень «E»). «W» и «I» — технические записи: рекламы нет,
     * зеркало сменилось, попытка повторена, пропал Wi-Fi; они уходят только с отчётом. Записи
     * «net» — отдельные попытки запросов: их итог пишет «load» (и старые версии писали их как «E»).
     */
    val forViewer: Boolean get() = level == 'E' && tag != TAG_ATTEMPT

    companion object {
        /** Отдельная попытка запроса; удался ли он в итоге, отсюда не видно. */
        const val TAG_ATTEMPT = "net"
        /** Данные не загрузились ни с одного зеркала или ответ не разобрался. */
        const val TAG_LOAD = "load"
    }
}

/**
 * Последние [capacity] записей журнала в памяти. Текст при записи сразу очищается от личного
 * ([Redact]): токен, email, логин или IP в журнал не попадают, даже если оказались в сообщении.
 */
class DiagLog(private val capacity: Int = CAPACITY) {
    private val entries = ArrayDeque<DiagEntry>(capacity)

    fun add(level: Char, tag: String, message: String, timeMs: Long) {
        val e = DiagEntry(timeMs, level, tag.take(24), Redact.text(message).take(MAX_MESSAGE))
        synchronized(this) {
            if (entries.size == capacity) entries.removeFirst()
            entries.addLast(e)
        }
    }

    fun restore(saved: List<DiagEntry>) = synchronized(this) {
        entries.clear()
        saved.takeLast(capacity).forEach { entries.addLast(it) }
    }

    fun snapshot(): List<DiagEntry> = synchronized(this) { entries.toList() }

    fun clear() = synchronized(this) { entries.clear() }

    companion object {
        const val CAPACITY = 200
        const val MAX_MESSAGE = 500
    }
}

/** Что никогда не уходит в журнал и отчёт (§6.8 «Приватность»). */
object Redact {
    private val urlQuery = Regex("""(https?://[^\s?#"']+)[?#][^\s"']*""")
    private val email = Regex("""[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}""")
    private val bearerToken = Regex("""(?i)\bbearer\s+[^\s"',;]+""")
    private val bearer = Regex("""(?i)(token|authorization|password|passkey)(["']?\s*[:=]\s*["']?)[^\s"',;&]+""")
    private val ipv4 = Regex("""\b(?:\d{1,3}\.){3}\d{1,3}\b""")
    private val longSecret = Regex("""\b[A-Za-z0-9_\-]{40,}\b""")

    fun text(s: String): String = s
        .replace(urlQuery) { it.groupValues[1] }
        .replace(email, "<email>")
        .replace(bearerToken, "Bearer <скрыто>")
        .replace(bearer) { it.groupValues[1] + it.groupValues[2] + "<скрыто>" }
        .replace(ipv4, "<ip>")
        .replace(longSecret, "<скрыто>")
}
