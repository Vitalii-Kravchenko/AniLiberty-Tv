package com.anilibertytv.shared.api

/** Базовые настройки API AniLiberty. */
object ApiConfig {
    /** Зеркала по умолчанию: основное и запасное. Актуальный список приходит из /app/status. */
    val defaultMirrors: List<String> = listOf("https://aniliberty.top", "https://anilibria.top")

    /** Префикс версии API, добавляется к адресу зеркала. */
    const val API_PREFIX = "/api/v1"

    /** Хост картинок (/storage/...). */
    const val CDN_HOST = "https://cdn.anilibria.top"

    const val CONNECT_TIMEOUT_MS = 10_000L
    const val REQUEST_TIMEOUT_MS = 20_000L

    /** User-Agent, чтобы на сервере наш клиент отличался от официального. */
    fun userAgent(appVersion: String): String = "AniLibertyTvBox/$appVersion (Android TV)"
}
