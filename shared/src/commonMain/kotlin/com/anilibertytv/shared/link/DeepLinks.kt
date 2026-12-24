package com.anilibertytv.shared.link

/** Куда ведёт ссылка (PLAN §6.5, «Открытие ссылок»). */
sealed interface LinkTarget {
    data class Release(val alias: String) : LinkTarget
    /** [fromTvHome] — карточка «Продолжить просмотр» Google TV: Назад из плеера ведёт на страницу этого аниме. */
    data class Player(val alias: String, val episodeId: String, val startSec: Int = -1, val fromTvHome: Boolean = false) : LinkTarget
    /** Поиск: запрос от Google Assistant («найди … в AniLiberty») или кнопка поиска пульта ([voice] — сразу слушать). */
    data class Search(val query: String? = null, val voice: Boolean = false) : LinkTarget
}

/**
 * Разбор ссылок:
 * - `https://aniliberty.top/anime/releases/release/{alias}` (и `anilibria.top`, `www.`) → страница релиза;
 * - `anilibertytv://release/{alias}` → страница релиза, с `?episode={id}` — сразу плеер, `&t={сек}` — с этого места,
 *   `&src=tvhome` — открыли с главного экрана Google TV (Watch Next).
 * Всё остальное — null (откроется главная).
 */
object DeepLinks {
    private val siteHosts = setOf("aniliberty.top", "anilibria.top")
    private val aliasRe = Regex("^[A-Za-z0-9._-]{1,200}$")

    /** Запрос поиска из интента `SEARCH` / `SEARCH_ACTION`: обрезаем пробелы и длину. */
    fun search(query: String?): LinkTarget.Search = LinkTarget.Search(query?.trim()?.take(100)?.ifEmpty { null })

    fun parse(url: String?): LinkTarget? {
        if (url.isNullOrBlank()) return null
        val schemeEnd = url.indexOf("://")
        if (schemeEnd <= 0) return null
        val scheme = url.substring(0, schemeEnd).lowercase()
        val rest = url.substring(schemeEnd + 3)
        val queryStart = rest.indexOfAny(charArrayOf('?', '#')).let { if (it < 0) rest.length else it }
        val authorityEnd = rest.indexOf('/').let { if (it < 0 || it > queryStart) queryStart else it }
        val host = rest.substring(0, authorityEnd).substringAfter('@').substringBefore(':').lowercase()
        val path = rest.substring(authorityEnd, queryStart).split('/').filter { it.isNotEmpty() }
        val query = query(rest.substring(queryStart))

        val alias: String = when (scheme) {
            "https", "http" -> {
                if (host.removePrefix("www.") !in siteHosts) return null
                if (path.size < 4 || path[0] != "anime" || path[1] != "releases" || path[2] != "release") return null
                path[3]
            }
            "anilibertytv" -> {
                if (host != "release" || path.isEmpty()) return null
                path[0]
            }
            else -> return null
        }
        if (!aliasRe.matches(alias)) return null
        val episode = query["episode"]?.takeIf { aliasRe.matches(it) }
        val t = query["t"]?.toIntOrNull()?.takeIf { it >= 0 } ?: -1
        return if (episode != null) LinkTarget.Player(alias, episode, t, fromTvHome = query["src"] == "tvhome") else LinkTarget.Release(alias)
    }

    private fun query(q: String): Map<String, String> {
        if (!q.startsWith("?")) return emptyMap()
        return q.drop(1).substringBefore('#').split('&').mapNotNull { part ->
            val k = part.substringBefore('=')
            val v = part.substringAfter('=', "")
            if (k.isEmpty()) null else k to v
        }.toMap()
    }
}
