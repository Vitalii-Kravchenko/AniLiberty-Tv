package com.anilibertytv.shared.input

/**
 * История поиска (§3.6): локально, до [LIMIT] запросов, новые сверху, без повторов (регистр
 * и лишние пробелы не важны). Пароли и логины сюда не попадают — история только у поиска.
 */
object SearchHistory {
    const val LIMIT = 20

    fun normalize(q: String): String = q.trim().replace(Regex("\\s+"), " ")

    fun add(history: List<String>, query: String): List<String> {
        val q = normalize(query)
        if (q.length < SearchRules.MIN_CHARS) return history
        return (listOf(q) + history.filterNot { it.equals(q, ignoreCase = true) }).take(LIMIT)
    }

    fun remove(history: List<String>, query: String): List<String> = history.filterNot { it.equals(query, ignoreCase = true) }

    /** Подсказки под клавиатурой: без запроса — вся история, с запросом — совпадения по началу слов. */
    fun suggestions(history: List<String>, query: String, limit: Int = 6): List<String> {
        val q = normalize(query).lowercase()
        if (q.isEmpty()) return history.take(limit)
        return history.filter { h ->
            val l = h.lowercase()
            l != q && (l.startsWith(q) || l.split(' ').any { it.startsWith(q) })
        }.take(limit)
    }

    /** Хранение в настройках одной строкой. */
    fun encode(history: List<String>): String = history.joinToString("\n")

    fun decode(s: String?): List<String> = s.orEmpty().split('\n').map { normalize(it) }.filter { it.isNotEmpty() }.take(LIMIT)
}

/** Живой поиск (§4.8): с 2 символов, через 400 мс после последней буквы. */
object SearchRules {
    const val MIN_CHARS = 2
    const val DELAY_MS = 400L

    fun shouldSearch(q: String): Boolean = SearchHistory.normalize(q).length >= MIN_CHARS
}
