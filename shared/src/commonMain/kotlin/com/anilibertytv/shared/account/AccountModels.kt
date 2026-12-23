package com.anilibertytv.shared.account

import com.anilibertytv.shared.model.AgeRatingDto
import com.anilibertytv.shared.model.EpisodeDto
import com.anilibertytv.shared.model.GenreDto
import com.anilibertytv.shared.model.PaginationDto
import com.anilibertytv.shared.model.ReleaseDto
import com.anilibertytv.shared.model.ValueDto
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull

// ── Вход (§7.1) ──

/** Ответ `POST /accounts/otp/get`: код для ввода на сайте и сколько секунд он живёт. */
@Serializable
data class OtpGetDto(
    val otp: OtpDto,
    @SerialName("remaining_time") val remainingTime: Double = 0.0,
)

@Serializable
data class OtpDto(
    val code: String,
    @SerialName("device_id") val deviceId: String? = null,
    @SerialName("expired_at") val expiredAt: String? = null,
)

/** `{ token }` — ответ входа по коду и по паролю. */
@Serializable
data class TokenDto(val token: String)

@Serializable
internal data class DeviceIdBody(@SerialName("device_id") val deviceId: String)

@Serializable
internal data class OtpLoginBody(val code: Int, @SerialName("device_id") val deviceId: String)

@Serializable
internal data class PasswordLoginBody(val login: String, val password: String)

// ── Профиль (§7.2) ──

@Serializable
data class AvatarDto(
    val preview: String? = null,
    val thumbnail: String? = null,
    val optimized: AvatarOptimizedDto? = null,
) {
    /** Лучший путь для круглого аватара. */
    fun best(): String? = optimized?.preview ?: preview ?: optimized?.thumbnail ?: thumbnail
}

@Serializable
data class AvatarOptimizedDto(val preview: String? = null, val thumbnail: String? = null)

@Serializable
data class TorrentsStatDto(val uploaded: Long = 0, val downloaded: Long = 0)

/**
 * Профиль `GET /accounts/users/me/profile`. Флаги рекламы недокументированы (§7.4),
 * поэтому все необязательные: если их нет, правило рекламы считает их выключенными.
 */
@Serializable
data class ProfileDto(
    val id: Int,
    val login: String? = null,
    val email: String? = null,
    val nickname: String? = null,
    val avatar: AvatarDto? = null,
    val torrents: TorrentsStatDto? = null,
    @SerialName("is_banned") val isBanned: Boolean = false,
    @SerialName("is_new") val isNew: Boolean = false,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("is_with_ads") val isWithAds: Boolean? = null,
    @SerialName("is_with_video_ads") val isWithVideoAds: Boolean? = null,
    @SerialName("is_with_video_ads_always") val isWithVideoAdsAlways: Boolean? = null,
    @SerialName("is_with_content_ads") val isWithContentAds: Boolean? = null,
) {
    /** Имя для меню и профиля: никнейм, иначе логин. */
    val displayName: String get() = nickname?.takeIf { it.isNotBlank() } ?: login.orEmpty()
}

// ── Избранное и коллекции (§7.3) ──

/** Пять коллекций сайта в его порядке (вкладки «Моё», панель «Коллекция»). */
enum class CollectionType(val apiValue: String) {
    Watching("WATCHING"),
    Planned("PLANNED"),
    Watched("WATCHED"),
    Postponed("POSTPONED"),
    Abandoned("ABANDONED");

    companion object {
        fun of(value: String?): CollectionType? = entries.firstOrNull { it.apiValue == value }
    }
}

@Serializable
internal data class ReleaseIdBody(@SerialName("release_id") val releaseId: Int)

@Serializable
internal data class CollectionBody(
    @SerialName("release_id") val releaseId: Int,
    @SerialName("type_of_collection") val type: String,
)

/** Сортировки избранного (как на сайте; у коллекций сортировки нет). */
enum class FavoriteSort(val apiValue: String) {
    FreshDesc("FRESH_AT_DESC"),
    FreshAsc("FRESH_AT_ASC"),
    CreatedDesc("CREATED_AT_DESC"),
    CreatedAsc("CREATED_AT_ASC"),
    RatingDesc("RATING_DESC"),
    RatingAsc("RATING_ASC"),
    YearDesc("YEAR_DESC"),
    YearAsc("YEAR_ASC"),
}

/**
 * Фильтры избранного (§4.10), как на сайте: жанры — у релиза должны быть все выбранные,
 * тип, год и возраст — любой из выбранных (проверено на сервере).
 */
@Serializable
data class FavoriteFilter(
    val genres: Set<Int> = emptySet(),
    val types: Set<String> = emptySet(),
    val years: Set<Int> = emptySet(),
    val ageRatings: Set<String> = emptySet(),
) {
    val isEmpty: Boolean get() = genres.isEmpty() && types.isEmpty() && years.isEmpty() && ageRatings.isEmpty()

    /** Сколько значений выбрано — число на кнопке «Фильтры». */
    val count: Int get() = genres.size + types.size + years.size + ageRatings.size

    /** Параметры `GET /accounts/users/me/favorites/releases`: `f[genres]=5,8`, `f[types]=TV`… */
    fun params(): List<Pair<String, String>> = buildList {
        if (genres.isNotEmpty()) add("f[genres]" to genres.sorted().joinToString(","))
        if (types.isNotEmpty()) add("f[types]" to types.sorted().joinToString(","))
        if (years.isNotEmpty()) add("f[years]" to years.sorted().joinToString(","))
        if (ageRatings.isNotEmpty()) add("f[age_ratings]" to ageRatings.sorted().joinToString(","))
    }
}

/** Значения для фильтров избранного: только то, что есть в избранном пользователя. */
@Serializable
data class FavoriteRefs(
    val genres: List<GenreDto> = emptyList(),
    val types: List<ValueDto> = emptyList(),
    val years: List<Int> = emptyList(),
    val ageRatings: List<AgeRatingDto> = emptyList(),
)

// ── История и таймкоды (§5.3) ──

/** Период и статус фильтра истории. */
enum class HistoryPeriod(val apiValue: String) { Today("today"), Yesterday("yesterday"), Week("week"), Month("month") }

enum class HistoryStatus(val apiValue: String) { Unwatched("unwatched"), Watched("watched") }

/** Запись истории: таймкод эпизода с самим эпизодом и его релизом. */
@Serializable
data class HistoryItemDto(
    val id: Long = 0,
    val time: Double = 0.0,
    @SerialName("is_watched") val isWatched: Boolean = false,
    @SerialName("updated_at") val updatedAt: String? = null,
    @SerialName("release_episode_id") val episodeId: String,
    @SerialName("release_episode") val episode: HistoryEpisodeDto? = null,
) {
    /** Досмотрена: отметка сайта или остановились на последних титрах (как у нас). */
    val done: Boolean
        get() = isWatched || com.anilibertytv.shared.player.PlaybackRules.isWatched(time.toInt(), episode?.duration ?: 0, episode?.ending)
}

/** Эпизод в истории: те же поля, что у [EpisodeDto], плюс релиз. */
@Serializable
data class HistoryEpisodeDto(
    val id: String,
    val name: com.anilibertytv.shared.model.SiteText? = null,
    val ordinal: Double = 0.0,
    val duration: Int? = null,
    val ending: com.anilibertytv.shared.model.SkipRangeDto? = null,
    val preview: com.anilibertytv.shared.model.ImageSetDto? = null,
    @SerialName("release_id") val releaseId: Int = 0,
    val release: ReleaseDto? = null,
) {
    val number: String
        get() = if (ordinal % 1.0 == 0.0) ordinal.toLong().toString() else ordinal.toString()
}

@Serializable
data class HistoryPageDto(
    val data: List<HistoryItemDto> = emptyList(),
    val meta: HistoryMetaDto = HistoryMetaDto(),
)

@Serializable
data class HistoryMetaDto(
    val pagination: PaginationDto = PaginationDto(),
    val counts: HistoryCountsDto? = null,
)

/** Счётчики под чипами фильтра истории. */
@Serializable
data class HistoryCountsDto(
    val today: Int = 0,
    val yesterday: Int = 0,
    val week: Int = 0,
    val month: Int = 0,
    val unwatched: Int = 0,
    val watched: Int = 0,
)

/** Таймкод эпизода релиза: `GET /anime/releases/{id}/episodes/timecodes` (с датой). */
@Serializable
data class EpisodeViewDto(
    val time: Double = 0.0,
    @SerialName("is_watched") val isWatched: Boolean = false,
    @SerialName("updated_at") val updatedAt: String? = null,
    @SerialName("release_episode_id") val episodeId: String,
)

/** Таймкод из аккаунта. [updatedAtMs] есть не у всех ответов (у списка-кортежей его нет). */
data class RemoteTimecode(
    val episodeId: String,
    val positionSec: Int,
    val watched: Boolean,
    val updatedAtMs: Long? = null,
)

/** Таймкод для отправки: `POST /accounts/users/me/views/timecodes`. */
@Serializable
data class TimecodeUpload(
    @SerialName("release_episode_id") val episodeId: String,
    val time: Int,
    @SerialName("is_watched") val watched: Boolean,
)

@Serializable
internal data class EpisodeIdBody(@SerialName("release_episode_id") val episodeId: String)

// ── Оценка (§4.4) ──

/** Своя оценка релиза: `score` 1..10 или null. */
@Serializable
data class OwnRatingDto(
    @SerialName("release_id") val releaseId: Int = 0,
    val score: Int? = null,
)

@Serializable
internal data class ScoreBody(val score: Int)

// ── Разбор кортежей ──

/**
 * Ответы-кортежи API. Сервер отдаёт массивы вместо объектов, чтобы список был короче:
 * таймкоды — `[episodeId, time, isWatched]`, коллекции — `[releaseId, "WATCHING"]`.
 * Неполные и странные элементы пропускаем, а не роняем весь список.
 */
object AccountTuples {
    fun timecodes(items: List<JsonArray>): List<RemoteTimecode> = items.mapNotNull { a ->
        val id = (a.getOrNull(0) as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return@mapNotNull null
        val time = (a.getOrNull(1) as? JsonPrimitive)?.doubleOrNull ?: 0.0
        val watched = (a.getOrNull(2) as? JsonPrimitive)?.booleanOrNull ?: false
        RemoteTimecode(id, time.toInt().coerceAtLeast(0), watched)
    }

    fun collections(items: List<JsonArray>): Map<Int, CollectionType> = buildMap {
        for (a in items) {
            val id = (a.getOrNull(0) as? JsonPrimitive)?.let { it.intOrNull ?: it.doubleOrNull?.toInt() } ?: continue
            val type = CollectionType.of((a.getOrNull(1) as? JsonPrimitive)?.content) ?: continue
            put(id, type)
        }
    }
}
