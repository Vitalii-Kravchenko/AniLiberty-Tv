package com.anilibertytv.shared.api

import com.anilibertytv.shared.mirror.MirrorManager
import com.anilibertytv.shared.model.AdEventDto
import com.anilibertytv.shared.model.AdMarkingDto
import com.anilibertytv.shared.model.AppStatusDto
import com.anilibertytv.shared.model.EpisodeDto
import com.anilibertytv.shared.model.FranchiseDto
import com.anilibertytv.shared.model.PromotionDto
import com.anilibertytv.shared.model.ReleaseDto
import com.anilibertytv.shared.model.ScheduleNowDto
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType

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

    /** Последние обновлённые релизы (ряд «Новые эпизоды»). */
    suspend fun latestReleases(limit: Int = 20): List<ReleaseDto> =
        get("/anime/releases/latest") { parameter("limit", limit) }

    /** Полный релиз с эпизодами и командой; [idOrAlias] — число или alias из ссылки сайта. */
    suspend fun release(idOrAlias: String): ReleaseDto =
        get("/anime/releases/$idOrAlias") { parameter("exclude", "torrents") }

    /** Один эпизод (плеер, Watch Next). */
    suspend fun episode(id: String): EpisodeDto = get("/anime/releases/episodes/$id")

    /** Промо-слайды главной. */
    suspend fun promotions(): List<PromotionDto> = get("/media/promotions")

    /** Расписание: вчера, сегодня, завтра. */
    suspend fun scheduleNow(): ScheduleNowDto = get("/anime/schedule/now")

    /** Рекомендации: общие или «Похожие» для релиза. */
    suspend fun recommended(releaseId: Int? = null, limit: Int = 14): List<ReleaseDto> =
        get("/anime/releases/recommended") {
            parameter("limit", limit)
            if (releaseId != null) parameter("release_id", releaseId)
        }

    /** Франшизы, в которые входит релиз (обычно одна или ни одной). */
    suspend fun franchisesOf(releaseId: Int): List<FranchiseDto> = get("/anime/franchises/release/$releaseId")

    /** Маркировка рекламных объявлений: erid, ИНН и название рекламодателя (§7.6). */
    suspend fun adMarkings(): List<AdMarkingDto> = get("/media/vasts")

    /** Адрес рекламного манифеста (VAST) на текущем зеркале — как у плеера сайта. */
    fun adManifestUrl(): String = mirrors.current.value + ApiConfig.API_PREFIX + "/media/manifest.xml"

    /**
     * Показ или переход по рекламному промо-слайду — как на сайте: `MEDIA_PROMOTION_VIEW`
     * (один раз за запуск) и `MEDIA_PROMOTION_CLICK`.
     */
    suspend fun registerPromotionEvent(eventType: String, promotionId: String) {
        mirrors.execute { base ->
            client.post(base + ApiConfig.API_PREFIX + "/ads/statistics/events/register") {
                contentType(ContentType.Application.Json)
                setBody(AdEventDto(eventType, promotionId))
            }
        }
    }

    companion object {
        const val PROMOTION_VIEW = "MEDIA_PROMOTION_VIEW"
        const val PROMOTION_CLICK = "MEDIA_PROMOTION_CLICK"
    }
}
