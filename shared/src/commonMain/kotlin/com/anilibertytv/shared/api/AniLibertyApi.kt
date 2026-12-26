package com.anilibertytv.shared.api

import com.anilibertytv.shared.catalog.CatalogFilter
import com.anilibertytv.shared.catalog.tidy
import com.anilibertytv.shared.mirror.MirrorCheck
import com.anilibertytv.shared.mirror.MirrorManager
import io.ktor.client.plugins.ResponseException
import io.ktor.client.request.head
import kotlinx.coroutines.CancellationException
import kotlin.time.TimeSource
import com.anilibertytv.shared.model.AdEventDto
import com.anilibertytv.shared.model.AdMarkingDto
import com.anilibertytv.shared.model.AgeRatingDto
import com.anilibertytv.shared.model.GenreDto
import com.anilibertytv.shared.model.MemberDto
import com.anilibertytv.shared.model.PageDto
import com.anilibertytv.shared.model.ScheduleItemDto
import com.anilibertytv.shared.model.SortingDto
import com.anilibertytv.shared.model.TeamDto
import com.anilibertytv.shared.model.TeamRoleDto
import com.anilibertytv.shared.model.TeamUserDto
import com.anilibertytv.shared.model.ValueDto
import com.anilibertytv.shared.model.VideoDto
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
    }.let { unique(it) as T }

    /** Статус API и актуальный список зеркал; список сразу передаётся менеджеру зеркал. */
    suspend fun appStatus(): AppStatusDto =
        get<AppStatusDto>("/app/status").also { mirrors.mergeFromStatus(it.endpoints) }

    /**
     * Проверка соединения с одним зеркалом (§7.5): `/app/status` прямо на нём, без перебора
     * и без смены текущего зеркала. Медленный ответ — тоже ответ, время показываем как есть.
     */
    suspend fun checkMirror(baseUrl: String): MirrorCheck = timed {
        val st = client.get(MirrorManager.normalize(baseUrl) + ApiConfig.API_PREFIX + "/app/status").body<AppStatusDto>()
        st.isAlive
    }

    /** Доступен ли сервер картинок: любой HTTP-ответ (даже 403 на корень) значит, что он живой. */
    suspend fun checkHost(url: String): MirrorCheck = timed {
        try {
            client.head(url)
        } catch (e: ResponseException) {
            if (e.response.status.value >= 500) return@timed false
        }
        true
    }

    private suspend inline fun timed(crossinline block: suspend () -> Boolean): MirrorCheck {
        val mark = TimeSource.Monotonic.markNow()
        return try {
            if (block()) MirrorCheck.Ok(mark.elapsedNow().inWholeMilliseconds) else MirrorCheck.Failed
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            MirrorCheck.Failed
        }
    }

    /** Последние обновлённые релизы (ряд «Новые эпизоды»). */
    suspend fun latestReleases(limit: Int = 20): List<ReleaseDto> =
        get("/anime/releases/latest") { parameter("limit", limit) }

    /** Полный релиз с эпизодами и командой; [idOrAlias] — число или alias из ссылки сайта. */
    suspend fun release(idOrAlias: String): ReleaseDto =
        get("/anime/releases/$idOrAlias") { parameter("exclude", "torrents") }

    /** Только картинки релиза: широкие кадры, постер и кадры серий (9 КБ вместо 40). */
    suspend fun releaseImages(id: Int): ReleaseDto =
        get("/anime/releases/$id") { parameter("include", "id,background_covers,poster,episodes.id,episodes.sort_order,episodes.preview") }

    /**
     * Несколько релизов одним запросом (§13.1 п.10): «Продолжить просмотр» аккаунта, история,
     * «Вышли новые серии». С эпизодами — нужны номер последнего и следующий после просмотренного.
     */
    suspend fun releasesByIds(ids: Collection<Int>, withEpisodes: Boolean = false): List<ReleaseDto> {
        if (ids.isEmpty()) return emptyList()
        return ids.distinct().chunked(50).flatMap { part ->
            get<PageDto<ReleaseDto>>("/anime/releases/list") {
                parameter("ids", part.joinToString(","))
                parameter("limit", part.size)
                parameter("exclude", if (withEpisodes) "members,torrents,description" else CatalogFilter.GRID_EXCLUDE)
            }.data
        }
    }

    /** Только номера серий нескольких релизов: не вышла ли следующая после досмотренной. */
    suspend fun episodeNumbers(ids: Collection<Int>): List<ReleaseDto> {
        if (ids.isEmpty()) return emptyList()
        return ids.distinct().chunked(50).flatMap { part ->
            get<PageDto<ReleaseDto>>("/anime/releases/list") {
                parameter("ids", part.joinToString(","))
                parameter("limit", part.size)
                parameter("include", "id,episodes.id,episodes.ordinal,episodes.sort_order")
            }.data
        }
    }

    /** Жанры, описание и день выхода серий нескольких релизов — «Продолжить просмотр» на главной. */
    suspend fun releaseTexts(ids: Collection<Int>): List<ReleaseDto> {
        if (ids.isEmpty()) return emptyList()
        return ids.distinct().chunked(50).flatMap { part ->
            get<PageDto<ReleaseDto>>("/anime/releases/list") {
                parameter("ids", part.joinToString(","))
                parameter("limit", part.size)
                parameter("include", "id,description,genres.id,genres.name,type,publish_day,is_ongoing,is_in_production,episodes_total,episodes.id,episodes.ordinal")
            }.data
        }
    }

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
    suspend fun franchisesOf(releaseId: Int): List<FranchiseDto> = get<List<FranchiseDto>>("/anime/franchises/release/$releaseId").map { it.tidy() }

    // ── Этап 2: каталог, поиск, расписание, жанры, франшизы, видео, команда ──

    /** Страница каталога (§4.7): [filter] — параметры `f[...]`, для сетки без описаний и эпизодов. */
    suspend fun catalog(filter: CatalogFilter, page: Int, limit: Int = 30): PageDto<ReleaseDto> =
        get("/anime/catalog/releases") {
            parameter("page", page)
            parameter("limit", limit)
            parameter("exclude", CatalogFilter.GRID_EXCLUDE)
            filter.queryParams().forEach { (k, v) -> parameter(k, v) }
        }

    suspend fun catalogGenres(): List<GenreDto> = get("/anime/catalog/references/genres")
    suspend fun catalogTypes(): List<ValueDto> = get("/anime/catalog/references/types")
    suspend fun catalogSeasons(): List<ValueDto> = get("/anime/catalog/references/seasons")
    suspend fun catalogSorting(): List<SortingDto> = get("/anime/catalog/references/sorting")
    suspend fun catalogAgeRatings(): List<AgeRatingDto> = get("/anime/catalog/references/age-ratings")
    suspend fun catalogPublishStatuses(): List<ValueDto> = get("/anime/catalog/references/publish-statuses")
    suspend fun catalogProductionStatuses(): List<ValueDto> = get("/anime/catalog/references/production-statuses")
    suspend fun catalogYears(): List<Int> = get("/anime/catalog/references/years")

    /** Живой поиск по названиям (§4.8). */
    suspend fun search(query: String): List<ReleaseDto> {
        val found = find(query)
        // «re:zero» сайт ищет одним словом и не находит ничего, «re zero» — находит
        val words = query.replace(SIGNS, " ").trim()
        return if (found.isNotEmpty() || words.length < 2 || words == query.trim()) found else find(words)
    }

    private suspend fun find(query: String): List<ReleaseDto> = get("/app/search/releases") { parameter("query", query) }

    /**
     * «Мне повезёт» (§4.7): случайные релизы — только id, адрес и название; фильтров API здесь не
     * принимает. Ответ на один и тот же запрос сервер помнит около 11 с.
     */
    suspend fun randomReleases(limit: Int): List<ReleaseDto> = get("/anime/releases/random") {
        parameter("limit", limit)
        parameter("include", "id,alias,name")
    }

    /** Расписание на неделю (§4.9): группировка по `release.publish_day.value`. */
    suspend fun scheduleWeek(): List<ScheduleItemDto> = get("/anime/schedule/week")

    /** Все жанры с картинками и количеством релизов (§4.11). */
    suspend fun genres(): List<GenreDto> = get("/anime/genres")

    suspend fun genre(id: Int): GenreDto = get("/anime/genres/$id")

    /** Релизы жанра постранично. */
    suspend fun genreReleases(id: Int, page: Int, limit: Int = 30): PageDto<ReleaseDto> =
        get("/anime/genres/$id/releases") {
            parameter("page", page)
            parameter("limit", limit)
            parameter("exclude", CatalogFilter.GRID_EXCLUDE)
        }

    /** Случайные жанры — ряд «Жанры» на главной (§4.3 п.10). */
    suspend fun randomGenres(limit: Int = 12): List<GenreDto> = get("/anime/genres/random") { parameter("limit", limit) }

    /** Случайные франшизы — ряд «Франшизы» на главной (§4.3 п.9). */
    suspend fun randomFranchises(limit: Int = 12): List<FranchiseDto> = get("/anime/franchises/random") { parameter("limit", limit) }

    /** Все франшизы (без списка частей). */
    suspend fun franchises(): List<FranchiseDto> = get("/anime/franchises")

    /** Франшиза со всеми частями по порядку. */
    suspend fun franchise(id: String): FranchiseDto = get<FranchiseDto>("/anime/franchises/$id").tidy()

    /** Ролики «Видео AniLiberty» (§4.3), новые сверху. */
    suspend fun videos(limit: Int = 20): List<VideoDto> = get("/media/videos") { parameter("limit", limit) }

    /** Команда релиза: озвучка, перевод, тайминг… (§4.4). */
    suspend fun releaseMembers(releaseId: Int): List<MemberDto> = get("/anime/releases/$releaseId/members")

    /** Лиги проекта (§4.14). */
    suspend fun teams(): List<TeamDto> = get("/teams/")

    suspend fun teamRoles(): List<TeamRoleDto> = get("/teams/roles")

    /** Все участники команды AniLiberty (~164), §4.14. */
    suspend fun teamUsers(): List<TeamUserDto> = get("/teams/users")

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
        private val SIGNS = Regex("[^\\p{L}\\p{N}]+")
        const val PROMOTION_VIEW = "MEDIA_PROMOTION_VIEW"
        const val PROMOTION_CLICK = "MEDIA_PROMOTION_CLICK"
    }
}
