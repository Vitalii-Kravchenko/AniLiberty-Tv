package com.anilibertytv.shared.api

import com.anilibertytv.shared.mirror.MirrorManager
import com.anilibertytv.shared.model.AppStatusDto
import com.anilibertytv.shared.model.ReleaseShortDto
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.get
import io.ktor.client.request.parameter

/**
 * Клиент API AniLiberty. Каждый запрос идёт через [MirrorManager],
 * поэтому при недоступности сайта автоматически используется зеркало.
 */
class AniLibertyApi(
    private val client: HttpClient,
    val mirrors: MirrorManager,
) {
    private suspend inline fun <reified T> get(
        path: String,
        crossinline params: HttpRequestBuilder.() -> Unit = {},
    ): T = mirrors.execute { base ->
        client.get(base + ApiConfig.API_PREFIX + path) { params() }.body<T>()
    }

    /** Статус API и актуальный список зеркал; список сразу передаётся менеджеру зеркал. */
    suspend fun appStatus(): AppStatusDto =
        get<AppStatusDto>("/app/status").also { mirrors.mergeFromStatus(it.endpoints) }

    /** Последние обновлённые релизы (рядок «Новые эпизоды»). */
    suspend fun latestReleases(limit: Int = 14): List<ReleaseShortDto> =
        get("/anime/releases/latest") { parameter("limit", limit) }
}
