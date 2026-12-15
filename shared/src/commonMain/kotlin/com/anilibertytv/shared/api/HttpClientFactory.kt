package com.anilibertytv.shared.api

import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.http.HttpHeaders
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json

/** Общий JSON: API присылает много полей, лишние игнорируем. */
val ApiJson: Json = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    coerceInputValues = true
}

/**
 * Создаёт HTTP-клиент. Движок передаёт платформа (на Android — OkHttp),
 * поэтому этот код без изменений пойдёт и на другие платформы.
 */
fun createHttpClient(engine: HttpClientEngine, userAgent: String): HttpClient =
    HttpClient(engine) {
        // 4xx/5xx превращаются в исключения: так зеркало понимает, что пора переключаться
        expectSuccess = true
        install(ContentNegotiation) { json(ApiJson) }
        install(HttpTimeout) {
            connectTimeoutMillis = ApiConfig.CONNECT_TIMEOUT_MS
            requestTimeoutMillis = ApiConfig.REQUEST_TIMEOUT_MS
            socketTimeoutMillis = ApiConfig.REQUEST_TIMEOUT_MS
        }
        defaultRequest { headers.append(HttpHeaders.UserAgent, userAgent) }
    }
