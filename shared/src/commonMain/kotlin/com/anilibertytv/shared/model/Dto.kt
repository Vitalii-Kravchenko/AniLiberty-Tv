package com.anilibertytv.shared.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Ответ `GET /app/status`. */
@Serializable
data class AppStatusDto(
    @SerialName("is_alive") val isAlive: Boolean = false,
    @SerialName("available_api_endpoints") val endpoints: List<String> = emptyList(),
    val request: RequestInfoDto? = null,
)

@Serializable
data class RequestInfoDto(
    val country: String? = null,
    @SerialName("iso_code") val isoCode: String? = null,
)

/** Значение-справочник API: `{ value, description }`. */
@Serializable
data class ValueDto(val value: String? = null, val description: String? = null)

/** День выхода: `{ value: 1..7, description: "Понедельник" }`. */
@Serializable
data class PublishDayDto(val value: Int? = null, val description: String? = null)

/** Возрастной рейтинг: `{ value: "R16_PLUS", label: "16+" }`. */
@Serializable
data class AgeRatingDto(
    val value: String? = null,
    val label: String? = null,
    @SerialName("is_adult") val isAdult: Boolean = false,
)

@Serializable
data class NameDto(val main: SiteText = "", val english: SiteText? = null, val alternative: SiteText? = null)

@Serializable
data class ImageSetDto(
    val src: String? = null,
    val preview: String? = null,
    val thumbnail: String? = null,
    val optimized: OptimizedImageDto? = null,
) {
    /** Лучший путь для постера: оптимизированный webp, если есть. */
    fun best(): String? = optimized?.src ?: optimized?.preview ?: src ?: preview

    /** Маленькая версия (фон из растянутой миниатюры, §8). */
    fun small(): String? = optimized?.thumbnail ?: thumbnail ?: best()
}

@Serializable
data class OptimizedImageDto(val src: String? = null, val preview: String? = null, val thumbnail: String? = null)

/** Оценки зрителей сайта: средняя, количество и распределение «1».."10" → число голосов. */
@Serializable
data class RatingDto(
    val average: Double? = null,
    val votes: Int = 0,
    val distribution: Map<String, Int> = emptyMap(),
)

/** Оценка на внешнем сайте (Шикимори, MAL). */
@Serializable
data class ExternalRatingDto(val rating: Double? = null, val votes: Int? = null, val url: String? = null)

@Serializable
data class GenreDto(
    val id: Int,
    val name: String = "",
    val image: ImageSetDto? = null,
    @SerialName("total_releases") val totalReleases: Int? = null,
)

/** Отрезок опенинга/эндинга в секундах; `start`/`stop` бывают null — тогда пропуска нет. */
@Serializable
data class SkipRangeDto(val start: Int? = null, val stop: Int? = null) {
    val isValid: Boolean get() = start != null && stop != null && stop > start
}

/** Эпизод релиза. Ссылки HLS — по качеству; любая может быть null. */
@Serializable
data class EpisodeDto(
    val id: String,
    val name: SiteText? = null,
    val ordinal: Double = 0.0,
    @SerialName("sort_order") val sortOrder: Int = 0,
    val opening: SkipRangeDto? = null,
    val ending: SkipRangeDto? = null,
    val preview: ImageSetDto? = null,
    @SerialName("hls_480") val hls480: String? = null,
    @SerialName("hls_720") val hls720: String? = null,
    @SerialName("hls_1080") val hls1080: String? = null,
    val duration: Int? = null,
    @SerialName("rutube_id") val rutubeId: String? = null,
    @SerialName("youtube_id") val youtubeId: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null,
    @SerialName("published_at") val publishedAt: String? = null,
    @SerialName("release_id") val releaseId: Int = 0,
    @SerialName("name_english") val nameEnglish: SiteText? = null,
) {
    /** Номер для интерфейса: «5», а для спецвыпусков вроде 5.5 — «5.5». */
    val number: String
        get() = if (ordinal % 1.0 == 0.0) ordinal.toLong().toString() else ordinal.toString()

    /** Есть ли хоть одно собственное видео (иначе — только внешний плеер, §7.6). */
    val hasHls: Boolean get() = hls480 != null || hls720 != null || hls1080 != null
}

/** Участник команды, работавший над релизом. */
@Serializable
data class MemberDto(
    val id: String,
    val role: ValueDto? = null,
    val nickname: SiteText = "",
)

/**
 * Релиз. Один класс для коротких списков (последние, расписание, рекомендации)
 * и для полной страницы: у списков `episodes`, `members` и `genres` просто пустые.
 */
@Serializable
data class ReleaseDto(
    val id: Int,
    val alias: String = "",
    val name: NameDto = NameDto(),
    val year: Int? = null,
    val type: ValueDto? = null,
    val season: ValueDto? = null,
    val poster: ImageSetDto? = null,
    val description: SiteText? = null,
    val notification: SiteText? = null,
    @SerialName("fresh_at") val freshAt: String? = null,
    @SerialName("is_ongoing") val isOngoing: Boolean = false,
    @SerialName("is_in_production") val isInProduction: Boolean = false,
    @SerialName("age_rating") val ageRating: AgeRatingDto? = null,
    @SerialName("publish_day") val publishDay: PublishDayDto? = null,
    @SerialName("episodes_total") val episodesTotal: Int? = null,
    @SerialName("average_duration_of_episode") val averageDuration: Int? = null,
    @SerialName("external_player") val externalPlayer: String? = null,
    @SerialName("is_blocked_by_geo") val isBlockedByGeo: Boolean = false,
    @SerialName("is_blocked_by_copyrights") val isBlockedByCopyrights: Boolean = false,
    @SerialName("added_in_users_favorites") val favorites: Int = 0,
    @SerialName("added_in_planned_collection") val inPlanned: Int = 0,
    @SerialName("added_in_watching_collection") val inWatching: Int = 0,
    @SerialName("added_in_watched_collection") val inWatched: Int = 0,
    @SerialName("added_in_postponed_collection") val inPostponed: Int = 0,
    @SerialName("added_in_abandoned_collection") val inAbandoned: Int = 0,
    val rating: RatingDto? = null,
    val shikimori: ExternalRatingDto? = null,
    val mal: ExternalRatingDto? = null,
    val genres: List<GenreDto> = emptyList(),
    @SerialName("latest_episode") val latestEpisode: EpisodeDto? = null,
    val episodes: List<EpisodeDto> = emptyList(),
    val members: List<MemberDto> = emptyList(),
    /**
     * Широкие фоновые кадры (1920×1080) и их миниатюры 32×18 для размытой подложки. В документации
     * API их нет, сайт их показывает; приходят только в полном релизе (`/anime/releases/{id}`).
     */
    @SerialName("background_covers") val backgroundCovers: List<BackgroundCoverDto> = emptyList(),
)

/** Фоновый кадр релиза: большой кадр и крошечная миниатюра для размытой подложки. */
@Serializable
data class BackgroundCoverDto(val preview: String? = null, val thumbnail: String? = null)

/** Старое имя краткого релиза — тот же класс. */
typealias ReleaseShortDto = ReleaseDto

/**
 * Промо-слайд главной (`/media/promotions`), §4.3: с релизом, объявление проекта (YouTube, Telegram,
 * новости) или реклама (`is_ad`, с пометкой «Реклама» и erid, §7.6). Картинка — баннер 2496×700.
 */
@Serializable
data class PromotionDto(
    val id: String,
    val title: SiteText? = null,
    val description: SiteText? = null,
    val image: ImageSetDto? = null,
    @SerialName("is_ad") val isAd: Boolean = false,
    val url: String? = null,
    @SerialName("url_label") val urlLabel: String? = null,
    @SerialName("ad_erid") val adErid: String? = null,
    @SerialName("ad_origin") val adOrigin: String? = null,
    val release: ReleaseDto? = null,
)

/** Событие рекламной статистики сайта (`POST /ads/statistics/events/register`). */
@Serializable
data class AdEventDto(
    @SerialName("event_type") val eventType: String,
    @SerialName("media_promotion_id") val mediaPromotionId: String? = null,
)

/** Элемент расписания (`/anime/schedule/now`, `/anime/schedule/week`). */
@Serializable
data class ScheduleItemDto(
    val release: ReleaseDto,
    @SerialName("full_season_is_released") val fullSeasonReleased: Boolean = false,
    @SerialName("published_release_episode") val publishedEpisode: EpisodeDto? = null,
    @SerialName("next_release_episode_number") val nextEpisodeNumber: Int? = null,
)

/** Ответ `/anime/schedule/now`. */
@Serializable
data class ScheduleNowDto(
    val today: List<ScheduleItemDto> = emptyList(),
    val tomorrow: List<ScheduleItemDto> = emptyList(),
    val yesterday: List<ScheduleItemDto> = emptyList(),
)

/** Франшиза, в которую входит релиз (`/anime/franchises/release/{id}`). */
@Serializable
data class FranchiseDto(
    val id: String,
    val name: SiteText = "",
    @SerialName("name_english") val nameEnglish: SiteText? = null,
    @SerialName("first_year") val firstYear: Int? = null,
    @SerialName("last_year") val lastYear: Int? = null,
    @SerialName("total_episodes") val totalEpisodes: Int? = null,
    @SerialName("total_releases") val totalReleases: Int? = null,
    @SerialName("total_duration") val totalDuration: String? = null,
    val image: ImageSetDto? = null,
    @SerialName("franchise_releases") val releases: List<FranchiseReleaseDto> = emptyList(),
)

@Serializable
data class FranchiseReleaseDto(
    @SerialName("sort_order") val sortOrder: Int = 0,
    @SerialName("release_id") val releaseId: Int = 0,
    val release: ReleaseDto? = null,
)

/** Маркировка рекламы (`/media/vasts`): по id объявления верхнего уровня из manifest.xml (§7.6). */
@Serializable
data class AdMarkingDto(
    val id: String,
    val url: String? = null,
    @SerialName("ad_erid") val erid: String? = null,
    @SerialName("ad_company_itn") val companyItn: String? = null,
    @SerialName("ad_company_name") val companyName: String? = null,
)

/** Страница списка: `{ data: [...], meta: { pagination } }` (каталог, релизы жанра). */
@Serializable
data class PageDto<T>(
    val data: List<T> = emptyList(),
    val meta: PageMetaDto = PageMetaDto(),
)

@Serializable
data class PageMetaDto(val pagination: PaginationDto = PaginationDto())

@Serializable
data class PaginationDto(
    val total: Int = 0,
    val count: Int = 0,
    @SerialName("per_page") val perPage: Int = 0,
    @SerialName("current_page") val currentPage: Int = 1,
    @SerialName("total_pages") val totalPages: Int = 1,
)

/** Вариант сортировки каталога: `{ value: "RATING_DESC", label: "Самый высокий рейтинг" }`. */
@Serializable
data class SortingDto(val value: String, val label: String = "", val description: String? = null)

/** Ролик «Видео AniLiberty» (`/media/videos`), §4.3: открывается в приложении YouTube. */
@Serializable
data class VideoDto(
    val id: Int,
    val url: String? = null,
    val title: SiteText = "",
    val views: Int = 0,
    val image: ImageSetDto? = null,
    @SerialName("video_id") val videoId: String? = null,
    @SerialName("is_announce") val isAnnounce: Boolean = false,
    @SerialName("created_at") val createdAt: String? = null,
)

/** Лига (команда) проекта: «0 Лига», «I Лига», «Академия»… (`/teams/`), §4.14. */
@Serializable
data class TeamDto(
    val id: String,
    val title: String = "",
    @SerialName("sort_order") val sortOrder: Int = 0,
    val description: String? = null,
)

/** Роль участника: «Актёр», «Звукорежиссёр»… (`/teams/roles`). */
@Serializable
data class TeamRoleDto(
    val id: String,
    val title: String = "",
    val color: String? = null,
    @SerialName("sort_order") val sortOrder: Int = 0,
)

/** Участник команды AniLiberty (`/teams/users`). Аватаров API не отдаёт. */
@Serializable
data class TeamUserDto(
    val id: String,
    val nickname: SiteText = "",
    @SerialName("is_intern") val isIntern: Boolean = false,
    @SerialName("is_vacation") val isVacation: Boolean = false,
    @SerialName("sort_order") val sortOrder: Int = 0,
    val team: TeamDto? = null,
    val roles: List<TeamRoleDto> = emptyList(),
)
