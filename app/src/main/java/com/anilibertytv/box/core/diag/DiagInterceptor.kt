package com.anilibertytv.box.core.diag

import com.anilibertytv.shared.diag.DiagEntry
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException

/**
 * Сбои сети в журнал (§6.8): адрес без параметров запроса (в них бывает токен), метод, код
 * или тип ошибки. Это отдельные попытки — технические записи, зритель видит только итог ([LoadFailure]).
 * Успешные ответы не пишутся. 401 тоже: это обычный выход по истёкшей сессии.
 *
 * Не пишутся и ожидаемые ответы, которые только засоряли журнал: HEAD — проверка, жив ли сервер
 * картинок (403 на корень — это «жив»), и запросы с меткой [DiagQuiet] — рекламная цепочка
 * (пустой ответ сети — обычное «объявлений нет», итог пишет сама реклама) и «быстрый старт»
 * (его прерывают, когда зритель уходит со страницы релиза).
 */
class DiagInterceptor(private val log: AppLog) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val req = chain.request()
        val quiet = req.tag(DiagQuiet::class.java) != null
        val where = "${req.method} ${req.url.host}${req.url.encodedPath}"
        val res = try {
            chain.proceed(req)
        } catch (e: IOException) {
            if (!quiet && !chain.call().isCanceled()) log.w(DiagEntry.TAG_ATTEMPT, "$where: ${e.javaClass.simpleName} ${e.message.orEmpty().take(120)}")
            throw e
        }
        if (!quiet && req.method != "HEAD" && res.code >= 400 && res.code != 401) log.w(DiagEntry.TAG_ATTEMPT, "$where → ${res.code}")
        return res
    }
}

/** Метка запроса OkHttp: его сбои в журнал не пишет [DiagInterceptor] — их итог пишет тот, кто спрашивал. */
object DiagQuiet
