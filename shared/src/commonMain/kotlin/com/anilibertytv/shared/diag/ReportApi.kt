package com.anilibertytv.shared.diag

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.ResponseException
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.parameters

/** Чем кончилась отправка описания к отчёту. */
enum class DescribeResult {
    Sent,
    /** К отчёту уже добавлено 5 описаний. */
    Limit,
    /** Отчёт старше 30 дней или не найден. */
    Expired,
    /** Сеть или сервер: можно повторить. */
    Failed,
}

/**
 * Сервер отчётов (§6.8): маленький Cloudflare Worker (tools/reports-worker). Ключ GitHub
 * хранится только там — приложение знает лишь адрес Worker.
 */
class ReportApi(private val client: HttpClient, private val baseUrl: String) {
    suspend fun send(p: ReportPayload): ReportAnswer = client.post("$baseUrl/report") {
        contentType(ContentType.Application.Json)
        setBody(p)
    }.body()

    /**
     * Описание с клавиатуры телевизора — тот же адрес и та же форма, что у страницы по QR-коду
     * (`POST /r/R-XXXX`, поле `text`). `source=tv`: Worker подпишет комментарий «с телевизора».
     */
    suspend fun describe(id: String, text: String): DescribeResult = try {
        client.submitForm(
            url = "$baseUrl/r/$id",
            formParameters = parameters {
                append("text", text.take(MAX_DESCRIPTION))
                append("source", "tv")
            },
        )
        DescribeResult.Sent
    } catch (e: ResponseException) {
        when (e.response.status) {
            HttpStatusCode.TooManyRequests -> DescribeResult.Limit
            HttpStatusCode.NotFound -> DescribeResult.Expired
            else -> DescribeResult.Failed
        }
    }

    companion object {
        /** Как в форме Worker: `maxlength="4000"`. */
        const val MAX_DESCRIPTION = 4_000
    }
}
