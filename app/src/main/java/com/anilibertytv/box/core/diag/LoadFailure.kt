package com.anilibertytv.box.core.diag

import com.anilibertytv.shared.diag.DiagEntry
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.ServerResponseException
import kotlinx.serialization.SerializationException
import java.net.SocketTimeoutException

/**
 * Запрос к AniLiberty не удался ни на одном зеркале (§6.8): одна понятная строка в журнал вместо
 * записей о каждой попытке. Нет интернета у самого зрителя — это не наша ошибка: запись
 * техническая, зритель её в журнале не видит.
 */
object LoadFailure {
    fun write(log: AppLog, e: Throwable, online: Boolean) {
        if (online) log.e(DiagEntry.TAG_LOAD, text(e)) else log.w(DiagEntry.TAG_LOAD, "нет интернета: ${e.javaClass.simpleName}")
    }

    fun text(e: Throwable): String {
        val chain = generateSequence(e) { it.cause }.take(5).toList()
        chain.firstNotNullOfOrNull { it as? ServerResponseException }?.let { r ->
            return "сервер AniLiberty ответил ошибкой ${r.response.status.value}: ${path(r)}"
        }
        return when {
            chain.any { it is HttpRequestTimeoutException || it is SocketTimeoutException } -> "сервер AniLiberty не ответил вовремя"
            chain.any { it is SerializationException } -> "ответ сервера не разобрать: ${e.message.orEmpty().lineSequence().first().take(160)}"
            else -> "сервер AniLiberty недоступен: ${chain.last().javaClass.simpleName}"
        }
    }

    private fun path(r: ServerResponseException) = r.response.call.request.url.encodedPath.removePrefix("/api/v1")
}
