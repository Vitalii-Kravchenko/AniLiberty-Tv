package com.anilibertytv.box.core.diag

import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException

/**
 * Сбои сети в журнал (§6.8): адрес без параметров запроса (в них бывает токен), метод, код
 * или тип ошибки. Успешные ответы не пишутся. 401 тоже: это обычный выход по истёкшей сессии.
 */
class DiagInterceptor(private val log: AppLog) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val req = chain.request()
        val where = "${req.method} ${req.url.host}${req.url.encodedPath}"
        val res = try {
            chain.proceed(req)
        } catch (e: IOException) {
            if (!chain.call().isCanceled()) log.e("net", "$where: ${e.javaClass.simpleName} ${e.message.orEmpty().take(120)}")
            throw e
        }
        if (res.code >= 400 && res.code != 401) log.w("net", "$where → ${res.code}")
        return res
    }
}
