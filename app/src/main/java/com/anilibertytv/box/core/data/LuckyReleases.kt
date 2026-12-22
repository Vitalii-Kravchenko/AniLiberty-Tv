package com.anilibertytv.box.core.data

import com.anilibertytv.shared.api.AniLibertyApi
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * «Мне повезёт» (§4.7) без повторов. Сервер помнит случайный ответ около 11 с: на тот же запрос
 * приходит то же аниме, и быстрые «Мне повезёт» → «Назад» → «Мне повезёт» открывали одно и то же
 * (жалоба с приставки). Поэтому берём сразу пачку (только id и адреса — меньше, чем один релиз
 * целиком), выдаём по одному и помним, что уже открывали. Второе нажатие заодно не ждёт сеть.
 */
@Singleton
class LuckyReleases @Inject constructor(private val api: AniLibertyApi) {
    private val mutex = Mutex()
    private val pile = ArrayDeque<String>()
    private val shown = LinkedHashSet<String>()
    private var asked = 0

    /** Следующее случайное аниме (alias или id); null — сервер ничего не дал. */
    suspend fun next(): String? = mutex.withLock {
        var last = emptyList<String>()
        repeat(TRIES) {
            if (pile.isEmpty()) {
                // другой размер пачки — для сервера другой запрос: старый запомненный ответ не придёт
                last = api.randomReleases(BATCH + asked++ % LIMITS).map { it.alias.ifEmpty { it.id.toString() } }
                pile += last.filter { it !in shown }
            }
            pile.removeFirstOrNull()?.let { return@withLock remember(it) }
        }
        // всё, что дал сервер, уже открывали — начинаем заново, но не с последнего
        val latest = shown.lastOrNull()
        shown.clear()
        (last.firstOrNull { it != latest } ?: last.firstOrNull())?.let(::remember)
    }

    private fun remember(key: String): String {
        shown += key
        if (shown.size > REMEMBER) shown.remove(shown.first())
        return key
    }

    internal companion object {
        const val BATCH = 20
        const val LIMITS = 5
        const val TRIES = 2
        const val REMEMBER = 200
    }
}
