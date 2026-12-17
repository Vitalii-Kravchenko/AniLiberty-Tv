package com.anilibertytv.shared.diag

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType

/**
 * Сервер отчётов (§6.8): маленький Cloudflare Worker (tools/reports-worker). Ключ GitHub
 * хранится только там — приложение знает лишь адрес Worker.
 */
class ReportApi(private val client: HttpClient, private val baseUrl: String) {
    suspend fun send(p: ReportPayload): ReportAnswer = client.post("$baseUrl/report") {
        contentType(ContentType.Application.Json)
        setBody(p)
    }.body()
}
